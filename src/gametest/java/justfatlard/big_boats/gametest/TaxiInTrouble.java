package justfatlard.big_boats.gametest;

import java.util.UUID;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipLock;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pandorical.npc.Npc;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import static justfatlard.big_boats.gametest.Quay.check;

/**
 * Every way a voyage goes wrong short of the server stopping: each time she is docked whole, the fare is
 * back in the passenger's hands, once, and the helmsman's program knows why.
 */
public final class TaxiInTrouble implements FabricClientGameTest {
	private static final String TO_LIGHTHOUSE = "on click\ntake emerald from clicker\nsail to Lighthouse\nend";

	enum Trouble { LOCKED, WALL, HELMSMAN_LOST, OVERBOARD, FAR_AWAY, CALLED_OFF, BERTH_TAKEN }

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		this.run(context, Trouble.values());
	}

	void run(ClientGameTestContext context, Trouble... troubles) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Quay quay = new Quay(context, world);
			quay.nameBerths();
			for (Trouble trouble : troubles) {
				switch (trouble) {
					case LOCKED -> this.locked(quay);
					case WALL -> this.wall(quay);
					case HELMSMAN_LOST -> this.helmsmanLost(quay);
					case OVERBOARD -> this.overboard(quay);
					case FAR_AWAY -> this.farAway(quay);
					case CALLED_OFF -> this.calledOff(quay);
					case BERTH_TAKEN -> this.berthTaken(quay);
				}
			}
		}
	}

	/** Locked by somebody else: refused at the mooring. */
	private void locked(Quay quay) {
		quay.board(3);
		Npc refused = quay.npc("refused", TO_LIGHTHOUSE);
		quay.run(s -> quay.ship.setLock(ShipLock.of(UUID.randomUUID(), "Somebody")));
		this.click(quay, refused);
		this.failed(quay, refused, "locked", 200);
		check(quay.ask(s -> quay.ship.isDocked()), "a locked ship was sailed");
		quay.at(quay.harbour, "refused a locked ship");
		quay.run(s -> {
			quay.ship.setLock(null);
			refused.discard();
		});
	}

	/** A wall from shore to shore, glass and torches with it, and no way round. */
	private void wall(Quay quay) {
		int x = quay.middle.getX(), y = quay.middle.getY(), z = quay.middle.getZ();
		quay.fill(x - Quay.WIDE, y - 3, z - 10, x + Quay.WIDE, y + 3, z - 10, "minecraft:glass");
		Npc blocked = this.setOut(quay, "blocked");
		this.failed(quay, blocked, "way", 2400);
		quay.whole("stopped by the wall");
		quay.playerOnDeck("stopped by the wall");
		quay.run(s -> {
			for (int across = -Quay.WIDE; across <= Quay.WIDE; across++) {
				for (int up = -3; up <= 3; up++) {
					check(quay.level(s).getBlockState(new BlockPos(x + across, y + up, z - 10)).is(Blocks.GLASS), "she broke the wall");
				}
			}
			blocked.discard();
		});
		quay.fill(x - Quay.WIDE, y - 3, z - 10, x + Quay.WIDE, y - 1, z - 10, "minecraft:water");
		quay.fill(x - Quay.WIDE, y, z - 10, x + Quay.WIDE, y + 3, z - 10, "minecraft:air");
	}

	/** The helmsman removed at sea. */
	private void helmsmanLost(Quay quay) {
		Npc lost = this.setOut(quay, "lost");
		quay.context.waitTicks(60);
		quay.run(s -> lost.discard());
		this.over(quay, "the helmsman lost");
	}

	/** The passenger over the side. */
	private void overboard(Quay quay) {
		int x = quay.middle.getX(), y = quay.middle.getY(), z = quay.middle.getZ();
		Npc left = this.setOut(quay, "left");
		quay.context.waitTicks(60);
		quay.run(s -> quay.player().teleportTo(x + 0.5, y + 3, z + 0.5));
		this.failed(quay, left, "left the ship", 600);
		quay.run(s -> left.discard());
		quay.whole("the passenger gone");
	}

	/** The passenger gone right across the world, and the ground under her with them. */
	private void farAway(Quay quay) {
		int x = quay.middle.getX(), y = quay.middle.getY(), z = quay.middle.getZ();
		Npc far = this.setOut(quay, "far");
		quay.server.runCommand("forceload remove all");
		quay.context.waitTicks(60);
		quay.run(s -> {
			quay.player().setGameMode(net.minecraft.world.level.GameType.CREATIVE);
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
			for (var npc : quay.level(s).getEntitiesOfClass(Npc.class, new net.minecraft.world.phys.AABB(quay.middle).inflate(120))) npc.discard();
		});
		quay.whole("the passenger far away");
		check(quay.emeralds() == 3, "gone far away, the passenger has " + quay.emeralds() + " emeralds of 3");
	}

	/** Her program taken away. */
	private void calledOff(Quay quay) {
		Npc called = this.setOut(quay, "called");
		quay.context.waitTicks(60);
		quay.run(s -> called.runProgram((justfatlard.pandorical.program.Program) null));
		this.over(quay, "the program taken away");
		quay.run(s -> called.discard());
	}

	/** Another ship lying in the berth. */
	private void berthTaken(Quay quay) {
		MultiBlockShipEntity ours = quay.ship;
		int blocks = quay.blocks;
		MultiBlockShipEntity theirs = quay.launch(quay.lighthouse);
		quay.ship = ours;
		quay.blocks = blocks;
		Npc waiting = this.setOut(quay, "waiting");
		this.failed(quay, waiting, "taken", 3600);
		quay.whole("the berth taken");
		quay.playerOnDeck("the berth taken");
		quay.run(s -> check(theirs.isDocked() && theirs.getHelmBlockPos().equals(quay.lighthouse) && theirs.getBlockCount() == blocks, "the ship in the berth was disturbed"));
	}

	private void click(Quay quay, Npc npc) {
		quay.run(s -> check(npc.answerWithProgram(quay.player()), "the NPC left the click"));
	}

	private Npc setOut(Quay quay, String handle) {
		quay.board(3);
		Npc npc = quay.npc(handle, TO_LIGHTHOUSE);
		this.click(quay, npc);
		check(quay.until(600, () -> !quay.ship.isDocked()) > 0, handle + ": she never cast off; " + quay.ask(s -> npc.getProgramFailure()));
		check(quay.emeralds() == 0, handle + ": the fare was not taken");
		return npc;
	}

	private void failed(Quay quay, Npc npc, String why, int within) {
		int ticks = quay.until(within, () -> npc.getProgramFailure() != null);
		String said = quay.ask(s -> npc.getProgramFailure());
		check(ticks > 0 && said.contains(why), "wanted a failure about '" + why + "', got " + said + ", she at " + quay.ask(s -> quay.ship.position()));
		quay.context.waitTicks(25);
		check(quay.emeralds() == 3, "after '" + said + "' the passenger has " + quay.emeralds() + " emeralds of 3");
		check(quay.ask(s -> npc.getMainHandItem().isEmpty()), "the helmsman kept the fare as well");
		Quay.said("in " + ticks + " ticks: " + said);
	}

	private void over(Quay quay, String when) {
		check(quay.until(400, () -> quay.ship.isDocked()) > 0, when + ": she never docked");
		quay.context.waitTicks(25);
		quay.whole(when);
		quay.playerOnDeck(when);
		check(quay.emeralds() == 3, when + ": the passenger has " + quay.emeralds() + " emeralds of 3");
	}
}
