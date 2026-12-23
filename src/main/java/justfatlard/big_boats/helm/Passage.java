package justfatlard.big_boats.helm;

import java.util.List;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipConfig;
import justfatlard.big_boats.ship.ShipPose;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Sails her over open water to a target that may move, by a course {@link SeaPlan} finds. She never goes
 * faster than she can stop in what she can see to be clear, unloaded ground counting as not clear.
 */
public final class Passage implements Pilot {
	private static final double CRUISE = ShipConfig.MAX_SPEED * 0.9;
	/** How far down the course she steers for. */
	private static final double AIM = 24;
	private static final double SEE_AHEAD = 48;
	private static final int LOOK_EVERY = 4, CHECK_EVERY = 20, REPLAN_AFTER = 100;
	/** A target gone further than this from where the course was laid for is laid for again. */
	private static final double MOVED = 12;
	private static final double SPARE = 2;

	private final Supplier<@Nullable Vec3> target;
	private final DoubleSupplier within;
	private @Nullable SeaChart chart;
	private @Nullable SeaPlan plan;
	private boolean narrow;
	private List<Vec3> course = List.of();
	private @Nullable Vec3 laidFor;
	private double laidWithin;
	private double room;
	private int next;
	private int age;
	private double clear;
	private int waited;
	private Vec3 lastGained = Vec3.ZERO;
	private boolean noWay;

	/** @param within how near the target is near enough */
	public Passage(Supplier<@Nullable Vec3> target, DoubleSupplier within) {
		this.target = target;
		this.within = within;
	}

	/** Ticks she has gained nothing, waiting on whatever is in the way. */
	public int waited() {
		return this.waited;
	}

	/** Whether the last course looked for was not to be found. She goes on looking. */
	public boolean noWay() {
		return this.noWay;
	}

	/** Whether she lies stopped, as near the target as was asked. */
	public boolean arrived(MultiBlockShipEntity ship) {
		Vec3 to = this.target.get();
		return to != null && this.distance(ship, to) <= Math.max(this.within.getAsDouble(), SeaChart.CELL * 0.75) && ship.speed() < 0.03;
	}

	private double distance(MultiBlockShipEntity ship, Vec3 to) {
		return Math.hypot(to.x - ship.getHelmX(), to.z - ship.getHelmZ());
	}

	@Override
	public Orders orders(MultiBlockShipEntity ship) {
		this.age++;
		Vec3 to = this.target.get();
		if (to == null || this.distance(ship, to) <= Math.max(this.within.getAsDouble(), 1)) {
			this.waited = 0;
			return new Orders(Throttle.toward(ship, 0), 0);
		}
		Vec3 at = new Vec3(ship.getHelmX(), 0, ship.getHelmZ());
		if (Math.hypot(at.x - this.lastGained.x, at.z - this.lastGained.z) > 1.5) {
			this.lastGained = at;
			this.waited = 0;
		} else {
			this.waited++;
		}
		this.layCourse(ship, at, to);
		if (this.course.isEmpty()) return new Orders(Throttle.toward(ship, 0), 0);
		return this.follow(ship, at);
	}

	private void layCourse(MultiBlockShipEntity ship, Vec3 at, Vec3 to) {
		Hull hull = Hull.of(ship, ship.getY());
		if (this.chart == null || !this.chart.covers(hull)) {
			this.chart = new SeaChart(ship.level(), hull);
			this.plan = null;
		}
		this.chart.newTick();
		if (this.plan == null) {
			boolean moved = this.laidFor == null || this.laidFor.distanceToSqr(to) > MOVED * MOVED || this.laidWithin != this.within.getAsDouble();
			boolean fouled = this.age % CHECK_EVERY == 0 && !this.course.isEmpty() && this.fouled(at);
			boolean stuck = this.waited > 0 && this.waited % REPLAN_AFTER == 0;
			if (!moved && !fouled && !stuck) return;
			this.narrow = false;
			this.begin(at, to, hull.turning() + SPARE);
		}
		if (this.plan.to().distanceToSqr(to) > MOVED * MOVED) this.begin(at, to, this.plan.room());
		switch (this.plan.work()) {
			case WORKING -> {}
			case FOUND -> {
				this.course = this.plan.course();
				this.room = this.plan.room();
				this.next = 0;
				this.noWay = false;
				this.plan = null;
			}
			case NONE -> {
				this.plan = null;
				// No water wide enough to turn in all the way: one only wide enough to sail down, then.
				if (!this.narrow && hull.beam() < hull.turning()) {
					this.narrow = true;
					this.begin(at, to, hull.beam() + SPARE);
				} else {
					this.noWay = true;
					this.course = List.of();
				}
			}
		}
	}

	private void begin(Vec3 at, Vec3 to, double room) {
		this.laidFor = to;
		this.laidWithin = this.within.getAsDouble();
		this.plan = new SeaPlan(this.chart, at, to, this.laidWithin, room);
	}

	/** Whether the course as far as she can see runs through something. */
	private boolean fouled(Vec3 at) {
		for (int i = this.next; i < this.course.size(); i++) {
			Vec3 point = this.course.get(i);
			double away = Math.hypot(point.x - at.x, point.z - at.z);
			if (away > SEE_AHEAD * 2) return false;
			if (away > this.room && this.chart.toll(SeaChart.cellAt(point.x, point.z), this.room) < 0) return true;
		}
		return false;
	}

	private Orders follow(MultiBlockShipEntity ship, Vec3 at) {
		int last = this.course.size() - 1;
		while (this.next < last && Math.hypot(this.course.get(this.next).x - at.x, this.course.get(this.next).z - at.z) < SeaChart.CELL) this.next++;
		int aim = this.next;
		for (int i = this.next + 1; i <= last && Math.hypot(this.course.get(i).x - at.x, this.course.get(i).z - at.z) <= AIM; i++) {
			if (SeaPlan.straight(this.chart, this.room, at, this.course.get(i))) aim = i;
		}
		this.next = aim;
		Vec3 toward = this.course.get(aim);
		double left = Math.hypot(toward.x - at.x, toward.z - at.z);
		for (int i = aim; i < last; i++) left += Math.hypot(this.course.get(i + 1).x - this.course.get(i).x, this.course.get(i + 1).z - this.course.get(i).z);

		ShipPose pose = ship.pose();
		double off = Hull.turnBetween(pose.yawRadians(), Hull.yawToward(ship, toward.x - at.x, toward.z - at.z));
		double speedNow = Hull.speedAhead(ship);
		if (left < 1.5) return new Orders(Throttle.toward(ship, 0), 0, 0,
			Math.clamp(toward.x - at.x, -Orders.MOST_WARP, Orders.MOST_WARP), Math.clamp(toward.z - at.z, -Orders.MOST_WARP, Orders.MOST_WARP));

		double speed = Math.min(CRUISE, Throttle.stoppingIn(left - 1));
		if (Math.abs(off) > Math.toRadians(50)) speed = 0;
		else if (Math.abs(off) > Math.toRadians(15)) speed = Math.min(speed, ShipConfig.HARBOUR_SPEED);
		if (this.age % LOOK_EVERY == 0 || this.clear <= 0) this.clear = this.clearAhead(ship, pose, speedNow);
		speed = Math.min(speed, Throttle.stoppingIn(this.clear - 3));

		// Hard over only when slow: at speed the wheel is eased, so the deck does not swing under anybody.
		double most = Math.abs(speedNow) <= ShipConfig.HARBOUR_SPEED ? 1 : 0.5;
		float wheel = (float) Math.clamp(off / ShipConfig.TURN_SPEED * 0.15, -most, most);
		return new Orders(Throttle.toward(ship, speed), wheel);
	}

	/** Blocks she could run on, as she is heading, before the first thing in her way. */
	private double clearAhead(MultiBlockShipEntity ship, ShipPose pose, double speedNow) {
		double hx = Hull.headingX(ship, pose.yawRadians()), hz = Hull.headingZ(ship, pose.yawRadians());
		double look = Math.min(SEE_AHEAD, Throttle.runOn(Math.max(speedNow, 0) + 0.05) + 8);
		for (double ahead = 2; ahead <= look; ahead += 2) {
			if (!ship.clearAt(new ShipPose(pose.helmX() + hx * ahead, pose.helmY(), pose.helmZ() + hz * ahead, pose.yawRadians()))) return ahead - 2;
		}
		return look == SEE_AHEAD ? SEE_AHEAD * 2 : look + 3;
	}
}
