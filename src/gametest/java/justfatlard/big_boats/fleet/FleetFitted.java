package justfatlard.big_boats.fleet;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.helm.Orders;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pvp_dimensions.api.GameRun;
import justfatlard.pvp_dimensions.api.Setting;
import justfatlard.pvp_dimensions.arena.Games;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What another mod may add to a fleet battle, and what its shots may do there: a piece in the rail, a
 * thing in the kit and a switch on the preset; the enemy's hull and helm, in port and at sea, and never
 * the gunner's own. One mod's failing leaves the battle and the other mod's part as they were.
 */
public final class FleetFitted implements FabricClientGameTest {
	private static final Setting.Toggle GILT = new Setting.Toggle("big-boats-justfatlard:gametest_gilt", "Gilt", "For the tests", false);
	/** In the rail, abeam and two ahead of the helm. */
	private static final int ALONG = 2;

	/** Adds one block to each rail, and tries to have the helm away. */
	public static final class Gilded implements FleetFitting {
		@Override
		public List<Setting> settings() {
			return List.of(GILT);
		}

		@Override
		public void fitOut(GameRun run, Hulls.Kind kind, Direction ahead, Map<BlockPos, BlockState> hull) {
			if (!run.toggle(GILT)) return;
			hull.replace(BlockPos.ZERO.relative(ahead, ALONG).relative(ahead.getClockWise(), kind.beam()), Blocks.GOLD_BLOCK.defaultBlockState());
			hull.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
		}

		@Override
		public void equip(GameRun run, ServerPlayer player) {
			if (run.toggle(GILT)) player.getInventory().add(new ItemStack(Items.GOLD_INGOT));
		}
	}

	/** Empties the hull, then fails. */
	public static final class Faulty implements FleetFitting {
		@Override
		public void fitOut(GameRun run, Hulls.Kind kind, Direction ahead, Map<BlockPos, BlockState> hull) {
			if (!run.toggle(GILT)) return;
			hull.clear();
			throw new IllegalStateException("this fitting always fails");
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, "big-boats-justfatlard", session -> {
			FleetBattle game = new FleetBattle();
			check(game.settings().contains(GILT), "another mod's switch is not among the battle's: " + game.settings());
			check(Games.settings(Games.game(game.id())).containsAll(game.settings()), "a switch of the battle's is not on the preset's menu: " + game.settings());
			FleetBattlePlays.Arena run = ask(session, server -> new FleetBattlePlays.Arena(server.overworld(), session.player().blockPosition().above(30)));
			run.flipped.add(GILT.key());

			ask(session, server -> {
				ServerLevel level = server.overworld();
				ServerPlayer player = session.player();
				game.begin(run);
				check(run.ended == null, "the battle ended as it began: " + run.ended);
				for (int team = 0; team < 2; team++) {
					check(FleetBattle.count(run, team)[2] == 78, "ship " + team + " is " + FleetBattle.count(run, team)[2] + " blocks");
					check(FleetBattle.shipOf(run, team).getBlocks().stream().filter(block -> block.blockState().is(Blocks.GOLD_BLOCK)).count() == 1, "ship " + team + " was not fitted out");
					check(level.getBlockState(FleetBattle.shipOf(run, team).getHelmBlockPos()).is(BigBoats.HELM_BLOCK), "a fitting took ship " + team + "'s helm away");
				}
				game.joined(run, player);
				check(player.getInventory().contains(new ItemStack(Items.GOLD_INGOT)), "the sailor was not handed what the fitting adds");

				MultiBlockShipEntity theirs = FleetBattle.shipOf(run, 1), ours = FleetBattle.shipOf(run, 0);
				Broadside helm = on(run, theirs, theirs.getHelmBlockPos(), player);
				check(helm != null && helm.helm(), "their helm in port was not theirs to be struck");
				helm.weaken(3);
				check(FleetBattle.count(run, 1)[0] == FleetBattle.HELM_STRENGTH - 3, "three off a helm left " + FleetBattle.count(run, 1)[0]);
				BlockPos gold = Strikes.dockedAt(theirs, gold(theirs));
				Broadside rail = on(run, theirs, gold, player);
				check(rail != null && !rail.helm(), "their rail in port was not struck, or passed for the helm");
				rail.hole(3);
				rail.kindle(3);
				check(level.getBlockState(gold).is(Blocks.GOLD_BLOCK) && FleetBattle.count(run, 1)[1] == 78, "in port, where the world's own blast does it, she was holed besides");
				check(on(run, ours, ours.getHelmBlockPos(), player) == null, "a gunner may strike their own ship");
				run.side = -1;
				check(on(run, theirs, gold, player) == null, "somebody on neither side may strike a ship");
				run.side = 0;
				check(on(run, theirs, gold.above(20), player) == null, "the air over her counts as her");
				for (MultiBlockShipEntity ship : List.of(ours, theirs)) {
					var hand = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
					hand.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
					level.addFreshEntity(hand);
					var refused = ship.takeHelm(hand, null, sailing -> Orders.NONE);
					check(refused == null, "she would not sail: " + (refused == null ? "" : refused.getString()));
				}
				return null;
			});
			session.waitTicks(10);

			ask(session, server -> {
				ServerLevel level = server.overworld();
				ServerPlayer player = session.player();
				MultiBlockShipEntity theirs = FleetBattle.shipOf(run, 1), ours = FleetBattle.shipOf(run, 0);
				check(!theirs.isDocked() && !ours.isDocked(), "the ships did not set sail");
				Vec3 at = world(theirs, gold(theirs).relativePos());
				Broadside rail = Broadside.on(level, theirs.getHold().virtual(gold(theirs).relativePos()), at, player);
				check(rail != null && !rail.helm(), "their rail at sea was not struck, or passed for the helm");
				check(Broadside.on(level, ours.getHold().virtual(gold(ours).relativePos()), world(ours, gold(ours).relativePos()), player) == null, "a gunner may strike their own ship at sea");

				// What burns beside the gold, which does not.
				rail.kindle(1.2);
				check(FleetBattle.alight(run, 1) >= 2, "only " + FleetBattle.alight(run, 1) + " of her blocks were set alight");
				check(FleetBattle.alight(run, 0) == 0, "the other ship was set alight too");
				Broadside.douse(level, at.add(0, 40, 0), 4);
				check(FleetBattle.alight(run, 1) >= 2, "a fire was put out from forty blocks off");
				Broadside.douse(level, at, 4);
				check(FleetBattle.alight(run, 1) == 0, FleetBattle.alight(run, 1) + " still burn where they were put out");

				rail.hole(1.2);
				int left = FleetBattle.count(run, 1)[1];
				check(left < 78 && left >= 78 - 6, "a small hole left her " + left + " of 78 blocks");
				check(theirs.getBlocks().stream().noneMatch(block -> block.blockState().is(Blocks.GOLD_BLOCK)), "the block that was struck is still there");
				RelativeBlockPos zero = new RelativeBlockPos(0, 0, 0);
				Broadside helm = Broadside.on(level, theirs.getHold().virtual(zero), world(theirs, zero), player);
				check(helm != null && helm.helm(), "their helm at sea was not struck");
				Broadside pilot = Broadside.on(level, theirs.getFirstPassenger(), world(theirs, zero), player);
				check(pilot != null && pilot.helm(), "their pilot was struck and their helm was not");
				check(Broadside.on(level, ours.getFirstPassenger(), world(ours, zero), player) == null, "a gunner's own pilot counts as the enemy's");
				check(Broadside.on(level, player, world(theirs, zero), player) == null, "somebody at no helm counts as a pilot");
				helm.hole(1.2);
				check(theirs.getBlocks().stream().anyMatch(ShipBlock::isHelm), "a hole took her helm");

				// Whoever lit it: a blast by the gunner's own ship costs them.
				int whole = FleetBattle.count(run, 0)[1];
				Broadside.blast(level, world(ours, gold(ours).relativePos()));
				check(FleetBattle.count(run, 0)[1] <= whole - 5, "a blast at her rail took " + (whole - FleetBattle.count(run, 0)[1]) + " blocks");
				check(FleetBattle.count(run, 0)[0] < FleetBattle.HELM_STRENGTH, "a blast near her helm did nothing to it");

				helm.weaken(FleetBattle.HELM_STRENGTH);
				game.tick(run);
				check(run.won == 0, "breaking their helm won " + run.won);
				check(Broadside.on(level, theirs.getHold().virtual(zero), world(theirs, zero), player) == null, "a battle already won still counts strikes");
				game.end(run);
				return null;
			});
		});
		System.out.println("[big-boats test] PASSED FleetFitted");
	}

	private static Broadside on(FleetBattlePlays.Arena run, MultiBlockShipEntity ship, BlockPos pos, ServerPlayer gunner) {
		return Broadside.on(run.level(), pos, Vec3.atCenterOf(pos), gunner);
	}

	private static ShipBlock gold(MultiBlockShipEntity ship) {
		return ship.getBlocks().stream().filter(block -> block.blockState().is(Blocks.GOLD_BLOCK)).findFirst().orElseThrow();
	}

	private static Vec3 world(MultiBlockShipEntity ship, RelativeBlockPos rel) {
		return ship.pose().toWorldPoint(new Vec3(rel.x() + 0.5, rel.y() + 0.5, rel.z() + 0.5));
	}

	private static <T> T ask(Smoke.Session session, Function<MinecraftServer, T> question) {
		AtomicReference<T> answer = new AtomicReference<>();
		session.onServer(server -> answer.set(question.apply(server)));
		return answer.get();
	}

	private static void check(boolean holds, String otherwise) {
		if (!holds) throw new AssertionError(otherwise);
	}
}
