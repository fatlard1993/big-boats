package justfatlard.big_boats.ship;

import justfatlard.big_boats.BigBoats;
import justfatlard.pandorical.api.PandoricalApi;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tells a player's richer ambience when they are aboard a ship at sea, as
 * {@code value("big-boats-justfatlard:aboard")}, and when she sits in the water rather than flying
 * over it, as {@code value("big-boats-justfatlard:afloat")}: her timbers creak, and the water laps
 * at her hull the faster for her speed. The strands that listen ship in this mod's assets.
 */
public final class ShipSounds {
	private ShipSounds() {}

	private static final String ABOARD = BigBoats.MOD_ID + ":aboard";
	private static final String AFLOAT = BigBoats.MOD_ID + ":afloat";
	private static final int EVERY = 20;
	/** The widest a ship's search box reaches at the 2,000-block cap, with room to spare. */
	private static final double SEARCH = 48;

	private record Heard(boolean aboard, boolean afloat) {}

	private static final Map<UUID, Heard> told = new HashMap<>();

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % EVERY != 0) return;
			for (ServerPlayer player : server.getPlayerList().getPlayers()) tell(player);
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> told.remove(handler.getPlayer().getUUID()));
	}

	private static void tell(ServerPlayer player) {
		MultiBlockShipEntity ship = sailing(player);
		Heard now = new Heard(ship != null, ship != null && inWater(ship));
		if (now.equals(told.getOrDefault(player.getUUID(), new Heard(false, false)))) return;
		told.put(player.getUUID(), now);
		try {
			PandoricalApi.setAmbience(player, ABOARD, now.aboard() ? 1.0F : 0.0F);
			PandoricalApi.setAmbience(player, AFLOAT, now.afloat() ? 1.0F : 0.0F);
		} catch (LinkageError olderPandorical) {
			// A Pandorical from before ambience values: nothing to tell.
		}
	}

	/** The sailing ship the player steers or stands within, or null. */
	private static MultiBlockShipEntity sailing(ServerPlayer player) {
		if (player.getRootVehicle() instanceof MultiBlockShipEntity ship) {
			return ship.getShipState() == MultiBlockShipEntity.ShipState.SAILING ? ship : null;
		}
		for (MultiBlockShipEntity ship : player.level().getEntitiesOfClass(MultiBlockShipEntity.class,
				player.getBoundingBox().inflate(SEARCH), s -> s.getShipState() == MultiBlockShipEntity.ShipState.SAILING)) {
			if (ship.getBoundingBox().inflate(ship.hullReach()).contains(player.position())) return ship;
		}
		return null;
	}

	/**
	 * Whether there is water at her keel. Her blocks are not in the world while she sails, so the
	 * column she stands in holds only the sea, or the air under a Windborne ship aloft.
	 */
	private static boolean inWater(MultiBlockShipEntity ship) {
		int keel = Integer.MAX_VALUE;
		for (ShipBlock block : ship.getBlocks()) keel = Math.min(keel, block.relativePos().y());
		if (keel == Integer.MAX_VALUE) return false;
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		int bottom = (int) Math.floor(ship.getY()) + keel;
		for (int y = bottom - 1; y <= bottom + 2; y++) {
			if (ship.level().getFluidState(at.set(ship.getBlockX(), y, ship.getBlockZ())).is(FluidTags.WATER)) return true;
		}
		return false;
	}
}
