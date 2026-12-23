package justfatlard.big_boats.gametest;

import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pandorical.npc.Npc;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.InstrumentItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static justfatlard.big_boats.gametest.Quay.check;

/**
 * The ferry called with a goat horn: blown on the other shore, she comes across empty, waiting for nobody.
 * One blown while she carries a passenger does not turn her round, one blown aboard makes its blower the
 * passenger, and what was paid ashore for a call she cannot answer comes back.
 */
public final class TaxiCalled implements FabricClientGameTest {
	private static final String CALLED = "on horn ponder\nsail to Harbour Town\nend\non horn sing\nsail to Lighthouse\nend\n"
		+ "on horn feel\ntake 1 emerald from clicker\nsail to Nowhere\nend\n"
		+ "on click\ntake 1 emerald from clicker\nsail to Lighthouse\nend\n";

	private Quay quay;
	private Npc npc;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			this.begin(context, world);
			this.paidAshore();
			this.hornAtSea();
			this.calledOver();
			this.calledFromDeck();
		}
	}

	private void begin(ClientGameTestContext context, TestSingleplayerContext world) {
		this.quay = new Quay(context, world);
		this.quay.nameBerths();
		// A pier at Harbour Town too, to be ashore on.
		int x = this.quay.harbour.getX(), y = this.quay.harbour.getY(), z = this.quay.harbour.getZ();
		this.quay.fill(x + 4, y - 4, z - 10, x + 5, y - 1, z + 10, "minecraft:stone_bricks");
		this.quay.board(3);
		this.npc = this.quay.npc("ferryman", CALLED);
	}

	/** Beside her but not aboard, for a berth there is not. */
	private void paidAshore() {
		this.quay.run(s -> this.npc.teleportTo(this.quay.harbour.getX() + 4.5, this.quay.harbour.getY(), this.quay.harbour.getZ() + 0.5));
		this.ashore(this.quay.harbour);
		this.blow("feel");
		check(this.quay.until(400, () -> this.npc.getProgramFailure() != null) > 0, "a call to a berth there is not never failed");
		this.quay.context.waitTicks(20);
		check(this.quay.emeralds() == 3, "paid ashore for a call she could not answer, the caller has " + this.quay.emeralds() + " emeralds of 3");
		this.atTheHelm();
		Quay.said("what was paid from the shore came back");
	}

	private void hornAtSea() {
		this.quay.board(3);
		this.quay.run(s -> check(this.npc.answerWithProgram(this.quay.player()), "the ferryman left the click"));
		check(this.quay.until(400, () -> !this.quay.ship.isDocked()) > 0, "she never cast off with her passenger: " + this.why());
		this.quay.context.waitTicks(100);
		int purse = this.quay.emeralds();
		this.blow("ponder");
		this.quay.context.waitTicks(40);
		this.blow("feel");
		check(this.quay.until(2400, () -> this.quay.ship.isDocked()) > 0, "she never docked after a horn at sea");
		this.quay.at(this.quay.lighthouse, "a horn blown at sea");
		this.quay.playerOnDeck("a horn blown at sea");
		check(this.quay.emeralds() == purse, "a horn blown at sea had her passenger pay again: " + this.quay.emeralds() + " emeralds of " + purse);
		this.quay.run(s -> check(this.npc.getMainHandItem().is(Items.EMERALD), "the fare was not earned: the ferryman holds " + this.npc.getMainHandItem()));
		this.quay.context.waitTicks(100);
		check(this.quay.ask(s -> this.quay.ship.isDocked()), "a horn blown at sea was answered once she docked");
		this.atTheHelm();
		Quay.said("a horn did not turn her round under her passenger");
	}

	private void calledOver() {
		boolean home = this.quay.ask(s -> this.quay.ship.getHelmBlockPos().equals(this.quay.harbour));
		BlockPos to = home ? this.quay.lighthouse : this.quay.harbour;
		this.ashore(to);
		String before = String.valueOf(this.why());
		this.blow(home ? "sing" : "ponder");
		// A passenger is waited for half a minute.
		check(this.quay.until(300, () -> !this.quay.ship.isDocked()) > 0, "called from the other shore, she did not cast off within 15 seconds");
		check(this.quay.until(2400, () -> this.quay.ship.isDocked()) > 0, "called over, she never docked");
		this.quay.whole("called over");
		this.quay.at(to, "called over");
		check(before.equals(String.valueOf(this.why())), "called over, the run failed: " + this.why());
		Quay.said("called from the other shore, she came over empty");
	}

	/** A passenger, so she stops for them when they are gone, as she would not for nobody. */
	private void calledFromDeck() {
		boolean home = this.quay.ask(s -> this.quay.ship.getHelmBlockPos().equals(this.quay.harbour));
		this.quay.board(0);
		this.blow(home ? "sing" : "ponder");
		check(this.quay.until(400, () -> !this.quay.ship.isDocked()) > 0, "called from her deck, she never cast off: " + this.why());
		this.quay.context.waitTicks(60);
		this.ashore(home ? this.quay.harbour : this.quay.lighthouse);
		check(this.quay.until(2400, () -> this.quay.ship.isDocked()) > 0, "her passenger gone, she never docked");
		this.quay.run(s -> check(!this.quay.ship.getHelmBlockPos().equals(home ? this.quay.lighthouse : this.quay.harbour),
			"whoever called from her deck was not her passenger: she lost them and carried on to the berth"));
		this.quay.whole("her passenger gone");
		Quay.said("called from her deck, she took the caller for her passenger");
	}

	private void atTheHelm() {
		this.quay.run(s -> {
			this.npc.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
			BlockPos helm = this.quay.ship.getHelmBlockPos();
			this.npc.teleportTo(helm.getX() + 0.5, helm.getY(), helm.getZ() + 1.5);
		});
	}

	private String why() {
		return this.quay.ask(s -> this.npc.getProgramFailure());
	}

	/** On the pier beside a berth. */
	private void ashore(BlockPos berth) {
		this.quay.run(s -> this.quay.player().teleportTo(berth.getX() + 4.5, berth.getY(), berth.getZ() + 2.5));
		this.quay.context.waitTicks(15);
		this.quay.run(s -> check(!this.quay.ship.isAboard(this.quay.player()), "the pier is aboard her"));
	}

	private void blow(String call) {
		this.quay.run(s -> {
			ServerPlayer player = this.quay.player();
			ItemStack horn = InstrumentItem.create(Items.GOAT_HORN, s.registryAccess().lookupOrThrow(Registries.INSTRUMENT)
				.getOrThrow(ResourceKey.create(Registries.INSTRUMENT, Identifier.withDefaultNamespace(call + "_goat_horn"))));
			player.getCooldowns().removeCooldown(player.getCooldowns().getCooldownGroup(horn));
			player.setItemInHand(InteractionHand.OFF_HAND, horn);
			check(player.gameMode.useItem(player, player.level(), horn, InteractionHand.OFF_HAND).consumesAction(), "the horn did not sound");
		});
	}
}
