package justfatlard.big_boats.taxi;

import java.util.ArrayList;
import java.util.List;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipPose;
import justfatlard.pandorical.api.PandoricalApi;
import justfatlard.pandorical.api.SailingApi;
import justfatlard.pandorical.api.Worker;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Ships a golem or an NPC sails for a program's {@code sail to}. Loaded only beside a Pandorical that has
 * the step: everything naming its {@code SailingApi} is reached from here.
 */
public final class Taxi {
	private Taxi() {}

	/** How near her a passenger in the water is put back on deck rather than left to swim. */
	static final double BACK_ABOARD = 64;

	private static final List<Voyage> UNDER_WAY = new ArrayList<>();
	private static final List<Landing> LANDINGS = new ArrayList<>();

	/** A passenger just docked, looked at once the snap has reached their client and come back. */
	private record Landing(ServerPlayer passenger, MultiBlockShipEntity ship, long at) {}

	public static void register() {
		PandoricalApi.sailing().provide(new SailingApi.Provider() {
			@Override
			public SailingApi.Voyage setOut(Worker worker, String to, @Nullable ServerPlayer passenger, ItemStack fare) {
				Voyage voyage = new Voyage(worker, to, passenger, fare);
				if (voyage.begin()) UNDER_WAY.add(voyage);
				return voyage;
			}

			@Override
			public @Nullable Entity mooredUnder(ServerLevel level, Vec3 feet) {
				return MultiBlockShipEntity.mooredUnder(level, feet);
			}

			@Override
			public boolean aboard(Worker worker, ServerPlayer player) {
				MultiBlockShipEntity ship = Voyage.shipToHand(worker);
				return ship != null && ship.isAboard(player);
			}
		});
		ServerLifecycleEvents.SERVER_STARTED.register(server -> Purse.of(server).cutOff());
		ServerTickEvents.END_SERVER_TICK.register(Taxi::tick);
		// Before the players are saved, so they are saved where they were set down and with their fares.
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (Voyage voyage : List.copyOf(UNDER_WAY)) voyage.serverStopping();
			UNDER_WAY.clear();
			LANDINGS.clear();
		});
	}

	private static void tick(MinecraftServer server) {
		for (Voyage voyage : List.copyOf(UNDER_WAY)) voyage.tick();
		UNDER_WAY.removeIf(Voyage::over);
		if (server.getTickCount() % 20 == 0) Purse.of(server).tick(server);
		long now = server.getTickCount();
		LANDINGS.removeIf(landing -> {
			if (now < landing.at()) return false;
			ServerPlayer passenger = landing.passenger();
			if (!passenger.isRemoved() && passenger.level() == landing.ship().level() && passenger.isInWater() && landing.ship().isDocked()
				&& landing.ship().distanceTo(passenger) < BACK_ABOARD) landing.ship().stepOntoDeck(passenger);
			return true;
		});
	}

	static boolean sailing(MultiBlockShipEntity ship) {
		return UNDER_WAY.stream().anyMatch(voyage -> voyage.ship() == ship && !voyage.over());
	}

	static void watchAshore(ServerPlayer passenger, MultiBlockShipEntity ship) {
		LANDINGS.add(new Landing(passenger, ship, passenger.level().getServer().getTickCount() + 15));
	}

	/**
	 * Moors her with every player aboard set down on the deck by the server itself, for when their clients
	 * will not be there to do it: a client walking a deck steps itself down as the drawn ship is hidden.
	 */
	static void moorForGood(MultiBlockShipEntity ship, ShipPose at) {
		ShipPose adrift = ship.pose();
		record Stood(ServerPlayer who, net.minecraft.world.phys.Vec3 where) {}
		List<Stood> aboard = new ArrayList<>();
		for (net.minecraft.world.entity.player.Player player : ship.level().players()) {
			if (player instanceof ServerPlayer who && !who.isPassenger() && ship.isAboard(who)) {
				aboard.add(new Stood(who, adrift.toLocalPoint(who.position())));
			}
		}
		ship.moor(at);
		for (Stood stood : aboard) {
			net.minecraft.world.phys.Vec3 spot = ship.pose().toWorldPoint(stood.where());
			stood.who().snapTo(spot.x, spot.y, spot.z);
			if (!ship.isAboard(stood.who())) ship.stepOntoDeck(stood.who());
		}
	}
}
