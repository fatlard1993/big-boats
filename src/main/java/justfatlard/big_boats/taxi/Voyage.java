package justfatlard.big_boats.taxi;

import java.util.UUID;
import justfatlard.big_boats.helm.Harbour;
import justfatlard.big_boats.helm.Lookout;
import justfatlard.big_boats.helm.Orders;
import justfatlard.big_boats.helm.Passage;
import justfatlard.big_boats.helm.Pilot;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipPose;
import justfatlard.big_boats.ship.ShipRiders;
import justfatlard.pandorical.api.SailingApi;
import justfatlard.pandorical.api.Worker;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * One trip: the helmsman to the helm, the passenger aboard, out of the harbour, across, and into the
 * berth. However it ends she is docked, the passenger is told, and the fare is the helmsman's if she got
 * there and the passenger's again if she did not.
 *
 * <p>With no passenger it is the same trip with nobody to wait for or lose.
 */
final class Voyage implements SailingApi.Voyage, Pilot {
	private enum Stage { TO_THE_HELM, ALL_ABOARD, LEAVING, CROSSING, FINDING_THE_BERTH, TO_THE_BERTH, BERTHING, HEAVING_TO, OVER }

	private static final double FIND_SHIP = 24;
	private static final int WALK_GIVE_UP = 400;
	private static final int BOARDING = 600;
	/** Time a clear way out or in may take to work out before it is given up on. */
	private static final int PLANNING = 400;
	/** How long she waits on something in her way, or a taken berth, before giving up. */
	private static final int PATIENCE = 600;
	private static final int OVERBOARD = 40;
	private static final int FINDING_ITS_FEET = 40;
	/** Past this the ground she sails over is leaving with the passenger, and she docks while there is some: her own length and more. */
	private static final double FAR_OFF = 96;
	/** How far a berth may be out when a ship of another shape lies in it, or something stands a little in it. */
	private static final int BERTH_GIVE = 3;

	private final Worker worker;
	private final String to;
	private final @Nullable ServerPlayer passenger;
	private final ItemStack fare;
	private final UUID id = UUID.randomUUID();
	private final ServerLevel level;

	private Stage stage = Stage.TO_THE_HELM;
	private SailingApi.State state = SailingApi.State.UNDER_WAY;
	private String why = "";
	private @Nullable MultiBlockShipEntity ship;
	private Berths.@Nullable Berth berth;
	private int ticks;
	private int overboard;
	private long arrivedAt;
	private boolean toldToWait;
	private @Nullable Harbour harbour;
	private @Nullable Passage passage;
	private @Nullable Component trouble;

	Voyage(Worker worker, String to, @Nullable ServerPlayer passenger, ItemStack fare) {
		this.worker = worker;
		this.to = to;
		this.passenger = passenger;
		this.fare = fare;
		this.level = (ServerLevel) worker.body().level();
	}

	@Override
	public SailingApi.State state() {
		// Set down this tick, it has nothing underfoot yet, and no way anywhere can be found for it.
		if (this.state == SailingApi.State.ARRIVED && !this.worker.body().onGround()
			&& this.level.getGameTime() - this.arrivedAt < FINDING_ITS_FEET) return SailingApi.State.UNDER_WAY;
		return this.state;
	}

	@Override
	public String why() {
		return this.why;
	}

	boolean over() {
		return this.stage == Stage.OVER;
	}

	@Nullable MultiBlockShipEntity ship() {
		return this.ship;
	}

	/** False when it was over before it began, having said so. */
	boolean begin() {
		this.berth = Berths.of(this.level.getServer()).find(this.to);
		this.ship = shipToHand(this.worker);
		if (this.passenger != null) {
			Purse.of(this.level.getServer()).begin(new Purse.Trip(this.id, this.passenger.getUUID(),
				this.ship == null ? this.id : this.ship.getUUID(), this.to, this.fare, false));
		}
		Component refusal = this.refusal();
		if (refusal != null) {
			this.fail(refusal);
			return false;
		}
		this.harbour = Harbour.leaving(this.ship);
		return true;
	}

	private @Nullable Component refusal() {
		if (this.berth == null) return say("no_berth", this.to);
		if (this.ship == null) return say("no_ship");
		if (!this.berth.helm().dimension().equals(this.level.dimension())) return say("other_world", this.berth.name());
		if (Taxi.sailing(this.ship)) return Component.translatable("big-boats.ship.occupied");
		Vec3 lies = new Vec3(this.berth.helm().pos().getX(), 0, this.berth.helm().pos().getZ());
		if (Math.hypot(lies.x - this.ship.getHelmX(), lies.z - this.ship.getHelmZ()) <= BERTH_GIVE) return say("already_there", this.berth.name());
		return this.ship.helmRefusal(this.worker.owner());
	}

	/** The moored ship the helmsman is on, or else the nearest. */
	static @Nullable MultiBlockShipEntity shipToHand(Worker worker) {
		LivingEntity body = worker.body();
		MultiBlockShipEntity nearest = null;
		double least = Double.MAX_VALUE;
		for (MultiBlockShipEntity each : body.level().getEntities(EntityTypeTest.forClass(MultiBlockShipEntity.class),
				body.getBoundingBox().inflate(FIND_SHIP), ship -> ship.isDocked() && !ship.isRemoved())) {
			double away = each.isAboard(body) ? -1 : each.distanceTo(body);
			if (away < least) {
				least = away;
				nearest = each;
			}
		}
		return nearest;
	}

	/** Every server tick: what goes on ashore, and everyone still being where they should. Steering is {@link #orders}. */
	void tick() {
		if (this.over()) return;
		LivingEntity body = this.worker.body();
		if (this.ship.isRemoved()) {
			this.fail(say("ship_lost"));
			return;
		}
		if (this.stage != Stage.TO_THE_HELM && this.stage != Stage.ALL_ABOARD) {
			this.watchPassenger();
			return;
		}
		if (body.isRemoved() || !body.isAlive()) {
			this.fail(say("helmsman_lost"));
			return;
		}
		if (this.passenger != null && this.gone(this.passenger)) {
			this.fail(say("passenger_left"));
			return;
		}
		if (this.harbour.work() == Harbour.Status.NONE) {
			this.fail(say("hemmed_in"));
			return;
		}
		this.ticks++;
		if (this.stage == Stage.TO_THE_HELM) this.toTheHelm(body);
		else this.allAboard(body);
	}

	private void toTheHelm(LivingEntity body) {
		double across = Math.hypot(body.getX() - this.ship.getX(), body.getZ() - this.ship.getZ());
		if (this.ship.isAboard(body) || across < 3 && Math.abs(body.getY() - this.ship.getY()) < 4) {
			this.worker.stand();
			this.stage = Stage.ALL_ABOARD;
			this.ticks = 0;
			if (this.passenger != null && !this.seated(this.passenger)) this.tell(say(this.mustSit() ? "sit_aboard" : "come_aboard", this.berth.name()));
			return;
		}
		this.worker.walkToward(this.ship.getHelmBlockPos());
		if (this.ticks > WALK_GIVE_UP) this.fail(say("no_way_aboard"));
	}

	/** A client that does not draw decks has nothing underfoot at sea, so its player rides on a seat or not at all. */
	private boolean mustSit() {
		return this.passenger != null && !ShipRiders.walksDecks(this.passenger);
	}

	private boolean seated(ServerPlayer player) {
		return this.ship.isAboard(player) && (player.isPassenger() || !this.mustSit());
	}

	private void allAboard(LivingEntity body) {
		if (this.passenger != null && !this.seated(this.passenger)) {
			if (this.ticks > BOARDING) this.fail(say("not_aboard"));
			return;
		}
		if (this.harbour.status() != Harbour.Status.FOUND) {
			if (this.ticks > BOARDING + PLANNING) this.fail(say("hemmed_in"));
			return;
		}
		Component refusal = this.ship.takeHelm(body, this.worker.owner(), this);
		if (refusal != null) {
			this.fail(refusal);
			return;
		}
		this.go(Stage.LEAVING);
		this.tell(say("casting_off", this.berth.name()));
	}

	private boolean gone(ServerPlayer player) {
		return player.isRemoved() || player.hasDisconnected() || !player.isAlive() || player.level() != this.level;
	}

	private void watchPassenger() {
		if (this.passenger == null) return;
		if (this.gone(this.passenger)) {
			// Nobody left to be jolted, and the ground under her goes with them: she stops now.
			this.trouble = say("passenger_left");
			this.moorNow();
			return;
		}
		if (this.passenger.distanceTo(this.ship) > FAR_OFF) {
			this.trouble = say("overboard");
			this.moorNow();
			return;
		}
		if (this.stage == Stage.BERTHING || this.stage == Stage.HEAVING_TO) return;
		this.overboard = this.ship.isAboard(this.passenger) ? 0 : this.overboard + 1;
		if (this.overboard > OVERBOARD) this.heaveTo(say("overboard"));
	}

	private void go(Stage stage) {
		this.stage = stage;
		this.ticks = 0;
	}

	@Override
	public Orders orders(MultiBlockShipEntity ship) {
		this.ticks++;
		return switch (this.stage) {
			case LEAVING -> {
				if (this.harbour.done()) {
					// To near the berth first: how to lie in it is not to be seen from here.
					this.passage = new Passage(this::berthAt, () -> this.standOff(ship));
					this.go(Stage.CROSSING);
					yield Orders.NONE;
				}
				if (this.harbour.heldUp(PATIENCE)) yield this.giveUp(ship, say("in_the_way"));
				yield this.harbour.orders(ship);
			}
			case CROSSING -> {
				if (this.passage.waited() > PATIENCE) yield this.giveUp(ship, say(this.passage.noWay() ? "no_way" : "in_the_way"));
				if (this.passage.arrived(ship)) this.go(Stage.FINDING_THE_BERTH);
				yield this.passage.orders(ship);
			}
			case FINDING_THE_BERTH -> this.findBerth(ship);
			case TO_THE_BERTH -> {
				if (this.passage.waited() > PATIENCE) yield this.giveUp(ship, say(this.passage.noWay() ? "no_way" : "in_the_way"));
				if (this.passage.arrived(ship)) this.go(Stage.BERTHING);
				yield this.passage.orders(ship);
			}
			case BERTHING -> {
				if (this.harbour.done()) {
					this.dockThere(ship);
					yield Orders.NONE;
				}
				if (this.harbour.heldUp(PATIENCE)) yield this.giveUp(ship, say("berth_taken", this.berth.name()));
				yield this.harbour.orders(ship);
			}
			case HEAVING_TO -> this.heavingTo(ship);
			default -> Orders.NONE;
		};
	}

	private Vec3 berthAt() {
		return new Vec3(this.berth.helm().pos().getX(), 0, this.berth.helm().pos().getZ());
	}

	/** Near enough the berth to see all round it, and clear of a ship working in or out of it. */
	private double standOff(MultiBlockShipEntity ship) {
		return 24 + Lookout.turningRoom(ship);
	}

	private Orders findBerth(MultiBlockShipEntity ship) {
		if (this.harbour == null || this.harbour.isLeaving() || this.harbour.status() == Harbour.Status.NONE && this.ticks % 100 == 0) {
			if (this.ticks % 20 != 1 && this.ticks % 100 != 0) return Orders.NONE;
			double height = ship.isWindborne() ? this.berth.helm().pos().getY() : ship.getY();
			ShipPose lie = Lookout.mooringClear(ship, this.berth.pose(height)) ? this.berth.pose(height)
				: Lookout.mooringNear(ship, this.berth.pose(height), BERTH_GIVE);
			if (lie != null && Lookout.sameWay(lie, this.berth.pose(height))) this.harbour = Harbour.entering(ship, lie);
		}
		if (this.harbour != null && !this.harbour.isLeaving()) {
			if (this.harbour.work() == Harbour.Status.FOUND) {
				Vec3 mouth = this.harbour.mouth();
				this.passage = new Passage(() -> mouth, () -> 0);
				this.go(Stage.TO_THE_BERTH);
				return Orders.NONE;
			}
		} else if (!this.toldToWait && this.ticks > 40) {
			this.toldToWait = true;
			this.tell(say("berth_waiting", this.berth.name()));
		}
		if (this.ticks > PATIENCE) return this.giveUp(ship, say(this.harbour == null || this.harbour.isLeaving() ? "berth_taken" : "no_way_in", this.berth.name()));
		return Orders.NONE;
	}

	private void dockThere(MultiBlockShipEntity ship) {
		ship.moor(ship.pose());
		this.arrive();
	}

	private Orders giveUp(MultiBlockShipEntity ship, Component why) {
		this.heaveTo(why);
		return Orders.NONE;
	}

	private void heaveTo(Component why) {
		if (this.stage == Stage.HEAVING_TO || this.over()) return;
		this.trouble = why;
		this.go(Stage.HEAVING_TO);
	}

	private Orders heavingTo(MultiBlockShipEntity ship) {
		if (ship.speed() > 0.02 && this.ticks < 100) return Pilot.stop(ship);
		// Tried again and again rather than docked onto something: a hull set down where there is no room comes apart.
		if (this.ticks % 20 == 0) {
			ShipPose mooring = Lookout.mooringNear(ship, ship.pose(), this.ticks < 200 ? 2 : 6);
			if (mooring != null) {
				ship.moor(mooring);
				this.fail(this.trouble);
			}
		}
		return Pilot.stop(ship);
	}

	/** Moors her this instant, whatever way she has on, as well as can be done. */
	private void moorNow() {
		if (this.ship != null && !this.ship.isRemoved() && !this.ship.isDocked()) {
			ShipPose mooring = Lookout.mooringNear(this.ship, this.ship.pose(), 6);
			if (mooring == null) {
				this.heaveTo(this.trouble);
				return;
			}
			Taxi.moorForGood(this.ship, mooring);
		}
		this.fail(this.trouble);
	}

	void serverStopping() {
		if (this.over()) return;
		this.trouble = say("stopping");
		this.moorNow();
		// Nowhere near to put her down whole: she is saved at sea, and docks where she lies when next loaded.
		if (!this.over()) this.fail(this.trouble);
	}

	@Override
	public void relieved(MultiBlockShipEntity ship) {
		if (!this.over()) this.fail(say("helmsman_lost"));
	}

	@Override
	public void abandon(String why) {
		if (this.over()) return;
		if (this.ship == null || this.ship.isDocked()) this.fail(say("called_off"));
		else this.heaveTo(say("called_off"));
	}

	private void arrive() {
		this.stage = Stage.OVER;
		this.state = SailingApi.State.ARRIVED;
		this.arrivedAt = this.level.getGameTime();
		this.tell(say("arrived", this.berth.name()));
		if (this.passenger == null) return;
		Taxi.watchAshore(this.passenger, this.ship);
		ItemStack earned = Purse.of(this.level.getServer()).earned(this.id);
		if (!earned.isEmpty()) this.worker.hold(earned);
	}

	private void fail(Component why) {
		this.stage = Stage.OVER;
		this.state = SailingApi.State.FAILED;
		this.why = why.getString();
		if (this.passenger == null) return;
		this.tell(why.copy().withStyle(ChatFormatting.YELLOW));
		if (this.ship != null && !this.gone(this.passenger)) Taxi.watchAshore(this.passenger, this.ship);
		Purse.of(this.level.getServer()).owe(this.level.getServer(), this.id);
	}

	private void tell(Component words) {
		if (this.passenger == null || this.passenger.hasDisconnected()) return;
		this.passenger.sendSystemMessage(Component.translatable("big-boats.taxi.says", this.worker.body().getDisplayName(), words));
	}

	private static Component say(String key, Object... with) {
		return Component.translatable("big-boats.taxi." + key, with);
	}
}
