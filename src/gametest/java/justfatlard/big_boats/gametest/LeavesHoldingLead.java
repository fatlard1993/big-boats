package justfatlard.big_boats.gametest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.util.Properties;
import java.util.function.Supplier;

import justfatlard.big_boats.ship.Christening;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A player whose connection drops with a lead tied to a ship has it with them when they come back. It is
 * given back before they are saved, and by the server's own thread, since it takes the lead's end off
 * the ship.
 */
public final class LeavesHoldingLead implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestDedicatedServerContext server = context.worldBuilder().createServer(onFreePort())) {
			TestDedicatedServerConnection connection = server.connect();
			connection.waitForChunksRender();
			ServerPlayer player = server.computeOnServer(s -> connection.getServerPlayer());
			BlockPos helm = server.computeOnServer(s -> player.blockPosition().offset(3, 1, 0));
			server.runCommand("gamemode survival @a");
			server.runCommand("forceload add %d %d".formatted(helm.getX(), helm.getZ()));
			// Up on a plank of her own, so the ground is no part of her.
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(helm.getX(), helm.getY(), helm.getZ()));
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				BlockPos fence = helm.east();
				level.setBlockAndUpdate(fence, Blocks.OAK_FENCE.defaultBlockState());
				Christening.Outcome outcome = Christening.launch(level, helm, ship -> {});
				check(outcome instanceof Christening.Launched, "not launched: " + outcome);
				player.getInventory().clearContent();
				player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD));
				UseBlockCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND,
					new BlockHitResult(Vec3.atCenterOf(fence), Direction.UP, fence, false));
				check(holding(player) && leads(player) == 0, "the lead was not tied: the scene is wrong");
			});
			String wrong = dropHeld(context, server, player, () ->
				holding(player) && leads(player) == 0 ? null : "the lead was let go off the server's thread");
			server.runOnServer(s -> check(s.overworld().getEntitiesOfClass(CopperGolem.class, new AABB(helm).inflate(20)).isEmpty(),
				"the lead's end is still on the ship"));
			TestDedicatedServerConnection again = server.connect();
			again.waitForChunksRender();
			server.runOnServer(s -> check(leads(again.getServerPlayer()) == 1, "back again, the player has " + leads(again.getServerPlayer()) + " leads"));
			again.close();
			check(wrong == null, wrong);
		}
	}

	private static boolean holding(ServerPlayer player) {
		return !Leashable.leashableInArea(player, held -> held.getLeashHolder() == player).isEmpty();
	}

	private static int leads(ServerPlayer player) {
		return player.getInventory().countItem(Items.LEAD);
	}

	/**
	 * Cuts the player's connection while the server's own thread is held, and gives what was wrong by the
	 * end of the hold, or null. What the drop does off that thread is done by then; what waits for it is not.
	 */
	private static @Nullable String dropHeld(ClientGameTestContext context, TestDedicatedServerContext server,
			ServerPlayer player, Supplier<@Nullable String> undone) {
		String wrong = server.computeOnServer(s -> {
			Minecraft.getInstance().getConnection().getConnection().disconnect(Component.literal("cut"));
			for (int i = 0; i < 100 && player.connection.isAcceptingMessages(); i++) sleep(50);
			check(!player.connection.isAcceptingMessages(), "the server never saw the connection drop: the scene is wrong");
			sleep(500);
			return undone.get();
		});
		context.waitFor(client -> client.level == null);
		context.waitTicks(20);
		context.setScreen(TitleScreen::new);
		server.runOnServer(s -> check(s.getPlayerList().getPlayers().isEmpty(), "the player is still on"));
		return wrong;
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			throw new AssertionError(e);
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

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}
}
