package justfatlard.big_boats.gametest;

import java.lang.reflect.Field;
import justfatlard.big_boats.helm.Orders;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.sea.AtSea;
import justfatlard.big_boats.ship.sea.Fire;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * What somebody on a slow connection can do aboard a ship at top speed. The server has them where her deck was a third of a
 * second ago, blocks astern of where they stand: her chest stays open to them, and their bucket lands where they threw it.
 */
public final class ReachAtSpeed implements FabricClientGameTest {
	private static final RelativeBlockPos CHEST = new RelativeBlockPos(2, 0, 0);
	private static final RelativeBlockPos PLANK = new RelativeBlockPos(0, -1, -2);
	private static final double TOP_SPEED = 0.8;
	private static final int LATE = 7;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Quay quay = new Quay(context, world);
			quay.board(0);
			quay.run(s -> {
				var cow = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
				cow.snapTo(quay.ship.getX(), quay.ship.getY(), quay.ship.getZ(), 0, 0);
				s.overworld().addFreshEntity(cow);
				var refused = quay.ship.takeHelm(cow, null, sailing -> Orders.NONE);
				Quay.check(refused == null, "she would not sail: " + refused);
			});
			context.waitTicks(10);
			quay.run(s -> {
				MultiBlockShipEntity ship = quay.ship;
				ServerPlayer player = quay.player();
				Quay.check(ship.getHold() != null, "she is not at sea");
				BlockPos chest = ship.getHold().virtual(CHEST);
				Vec3 spot = new Vec3(CHEST.x() + 0.5, 0, CHEST.z() + 0.5 - 4.2);

				sail(ship, 0);
				seenAt(player, ship, spot, 0);
				Quay.check(AtSea.inReach(player, chest, 4), "a chest four blocks off is out of reach on a ship lying still");
				seenAt(player, ship, spot, LATE * TOP_SPEED);
				Quay.check(!AtSea.inReach(player, chest, 4), "a chest ten blocks off is in reach on a ship lying still");
				sail(ship, TOP_SPEED);
				Quay.check(AtSea.inReach(player, chest, 4), "a chest shuts on somebody seven ticks late at top speed");
				seenAt(player, ship, spot, 20);
				Quay.check(!AtSea.inReach(player, chest, 4), "a chest stays open to somebody left twenty blocks astern");

				var plank = ship.getBlocks().stream().filter(block -> block.relativePos().equals(PLANK)).findFirst().orElseThrow();
				Quay.check(ship.fire().light(plank, s.overworld().getRandom()), "her deck would not burn");
				player.setXRot(90);
				Vec3 above = new Vec3(PLANK.x() + 0.5, 0, PLANK.z() + 0.5);
				player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
				seenAt(player, ship, above, 20);
				Quay.check(Fire.thrownWater(player, InteractionHand.MAIN_HAND) == InteractionResult.PASS, "water thrown twenty blocks astern put out her fire");
				seenAt(player, ship, above, LATE * TOP_SPEED);
				Quay.check(Fire.thrownWater(player, InteractionHand.MAIN_HAND) == InteractionResult.SUCCESS && ship.fire().alight() == 0,
					"water thrown on a fire seven ticks late at top speed misses it");
				Quay.check(player.getMainHandItem().is(Items.BUCKET), "the bucket is still full");
				sail(ship, 0);
				seenAt(player, ship, above, 0);
			});
		}
	}

	/** Puts the server's idea of the player this far astern of a spot on her deck. */
	private static void seenAt(ServerPlayer player, MultiBlockShipEntity ship, Vec3 spot, double astern) {
		player.setPos(ship.pose().toWorldPoint(spot).add(0, 0, -astern));
	}

	/** Her way through the water, for as long as this tick lasts: southward, along her deck. */
	private static void sail(MultiBlockShipEntity ship, double speed) {
		try {
			Field physics = MultiBlockShipEntity.class.getDeclaredField("physics");
			physics.setAccessible(true);
			Object way = physics.get(ship);
			Field south = way.getClass().getDeclaredField("velocityZ");
			south.setAccessible(true);
			south.set(way, speed);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not give her way", e);
		}
	}
}
