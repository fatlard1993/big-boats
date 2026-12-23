package justfatlard.big_boats.taxi;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Every fare from the moment it is paid until it is earned or given back, saved with the world. It is in
 * here and nowhere else, neither in the helmsman's hand nor the passenger's, so nothing that becomes of
 * either loses it or makes two of it. A trip still under way when the world is next opened was cut off by
 * the server going down, and is owed back.
 */
final class Purse extends SavedData {
	/** One passenger's trip. {@code ship} is where to look if they have to be helped back aboard. */
	record Trip(UUID id, UUID passenger, UUID ship, String to, ItemStack fare, boolean over) {
		static final Codec<Trip> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			UUIDUtil.CODEC.fieldOf("id").forGetter(Trip::id),
			UUIDUtil.CODEC.fieldOf("passenger").forGetter(Trip::passenger),
			UUIDUtil.CODEC.fieldOf("ship").forGetter(Trip::ship),
			Codec.STRING.fieldOf("to").forGetter(Trip::to),
			ItemStack.OPTIONAL_CODEC.fieldOf("fare").forGetter(Trip::fare),
			Codec.BOOL.fieldOf("over").forGetter(Trip::over)
		).apply(instance, Trip::new));

		Trip ended() {
			return new Trip(this.id, this.passenger, this.ship, this.to, this.fare, true);
		}
	}

	private static final Codec<Purse> CODEC = Trip.CODEC.listOf().xmap(Purse::new, purse -> List.copyOf(purse.trips));
	private static final SavedDataType<Purse> TYPE = new SavedDataType<>(BigBoats.id("fares"), Purse::new, CODEC, DataFixTypes.LEVEL);
	/** Long enough after joining for the ship they were on to be loaded round them. */
	private static final int SETTLED_IN = 60;

	private final List<Trip> trips;

	private Purse() {
		this(List.of());
	}

	private Purse(List<Trip> trips) {
		this.trips = new ArrayList<>(trips);
	}

	static Purse of(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	void begin(Trip trip) {
		this.trips.add(trip);
		this.setDirty();
	}

	/** She got there: the fare, for whoever earned it. Empty if the trip is not under way. */
	ItemStack earned(UUID trip) {
		for (Iterator<Trip> it = this.trips.iterator(); it.hasNext(); ) {
			Trip each = it.next();
			if (!each.id().equals(trip) || each.over()) continue;
			it.remove();
			this.setDirty();
			return each.fare().copy();
		}
		return ItemStack.EMPTY;
	}

	/** She did not: owed to the passenger, now if they are here to take it. */
	void owe(MinecraftServer server, UUID trip) {
		this.trips.replaceAll(each -> each.id().equals(trip) ? each.ended() : each);
		this.setDirty();
		for (Trip each : List.copyOf(this.trips)) {
			if (!each.id().equals(trip)) continue;
			ServerPlayer passenger = server.getPlayerList().getPlayer(each.passenger());
			if (passenger != null && here(passenger)) this.giveBack(passenger, each);
		}
	}

	/** Trips the last session never finished. */
	void cutOff() {
		if (this.trips.stream().allMatch(Trip::over)) return;
		this.trips.replaceAll(Trip::ended);
		this.setDirty();
	}

	void tick(MinecraftServer server) {
		if (this.trips.isEmpty()) return;
		for (Trip trip : List.copyOf(this.trips)) {
			if (!trip.over()) continue;
			ServerPlayer passenger = server.getPlayerList().getPlayer(trip.passenger());
			if (passenger == null || passenger.tickCount < SETTLED_IN || !here(passenger)) continue;
			passenger.sendSystemMessage(Component.translatable("big-boats.taxi.cut_off", trip.to()).withStyle(ChatFormatting.YELLOW));
			if (passenger.isInWater() && passenger.level().getEntity(trip.ship()) instanceof MultiBlockShipEntity ship
				&& ship.isDocked() && ship.distanceTo(passenger) < Taxi.BACK_ABOARD) ship.stepOntoDeck(passenger);
			this.giveBack(passenger, trip);
		}
	}

	private static boolean here(ServerPlayer player) {
		return player.isAlive() && !player.isRemoved() && !player.hasDisconnected()
			&& !justfatlard.pandorical.api.PandoricalApi.isClosed(player);
	}

	private void giveBack(ServerPlayer passenger, Trip trip) {
		if (!this.trips.remove(trip)) return;
		this.setDirty();
		if (trip.fare().isEmpty()) return;
		passenger.sendSystemMessage(Component.translatable("big-boats.taxi.fare_back", trip.fare().getCount(), trip.fare().getHoverName()));
		passenger.getInventory().placeItemBackInInventory(trip.fare().copy(), Prediction.SERVER_ONLY);
	}
}
