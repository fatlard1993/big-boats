package justfatlard.big_boats.helm;

import java.util.List;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipConfig;
import justfatlard.big_boats.ship.ShipPose;

/** Sails a way {@link HarbourPlan} found, dead slow and to the block, so she can lie an inch off a pier. */
final class HarbourRun {
	private static final double SPEED = ShipConfig.HARBOUR_SPEED * 0.85;
	private static final double ON_THE_SPOT = 0.004;

	private final List<HarbourPlan.Node> way;
	private final double height;
	private int next;
	private double leastLeft = Double.MAX_VALUE;
	private int waited;

	/** @param height the helm's height to sail it at, which only a Windborne ship can change to */
	HarbourRun(List<HarbourPlan.Node> way, double height) {
		this.way = way;
		this.height = height;
	}

	boolean done() {
		return this.next >= this.way.size();
	}

	/** Ticks with nothing gained on the next step of it. */
	int waited() {
		return this.waited;
	}

	Orders orders(MultiBlockShipEntity ship) {
		ShipPose pose = ship.pose();
		while (!this.done()) {
			HarbourPlan.Node node = this.way.get(this.legEnd());
			double dx = node.x() - pose.helmX(), dz = node.z() - pose.helmZ();
			double turn = Hull.turnBetween(pose.yawRadians(), HarbourPlan.yawOf(node.quarter()));
			double rise = ship.isWindborne() ? this.height - pose.helmY() : 0;
			boolean there = Math.abs(dx) < ON_THE_SPOT && Math.abs(dz) < ON_THE_SPOT && Math.abs(turn) < 0.001 && Math.abs(rise) < 0.02;
			if (there && Math.abs(Hull.speedAhead(ship)) < 0.02) {
				this.next = this.legEnd() + 1;
				this.leastLeft = Double.MAX_VALUE;
				this.waited = 0;
				continue;
			}
			double left = Math.abs(dx) + Math.abs(dz) + Math.abs(turn) * 4 + Math.abs(rise);
			if (left < this.leastLeft - 0.01) {
				this.leastLeft = left;
				this.waited = 0;
			} else {
				this.waited++;
			}
			float climb = (float) Math.clamp(rise / ShipConfig.CLIMB_SPEED, -1, 1);
			// Height first, then her heading, then the run: one thing at a time, as the way was tried.
			if (Math.abs(rise) >= 0.02) return new Orders(Throttle.toward(ship, 0), 0, climb, 0, 0);
			float wheel = (float) Math.clamp(turn / ShipConfig.TURN_SPEED, -1, 1);
			if (Math.abs(turn) >= 0.001) {
				boolean stopped = Math.abs(Hull.speedAhead(ship)) < 0.02;
				return new Orders(Throttle.toward(ship, 0), stopped ? wheel : 0);
			}
			double hx = Hull.headingX(ship, pose.yawRadians()), hz = Hull.headingZ(ship, pose.yawRadians());
			double along = dx * hx + dz * hz;
			double offX = dx - along * hx, offZ = dz - along * hz;
			if (Math.abs(along) < 0.6) {
				return new Orders(Throttle.toward(ship, 0), 0, 0, warp(dx), warp(dz));
			}
			double speed = Math.min(SPEED, Throttle.stoppingIn(Math.abs(along) - 0.4)) * Math.signum(along);
			return new Orders(Throttle.toward(ship, speed), 0, 0, warp(offX), warp(offZ));
		}
		return Orders.NONE;
	}

	private static double warp(double off) {
		return Math.clamp(off, -Orders.MOST_WARP, Orders.MOST_WARP);
	}

	/** The last node reached from the next one without turning or changing between ahead and astern. */
	private int legEnd() {
		int end = this.next;
		if (end == 0) return 0;
		HarbourPlan.Node before = this.way.get(end - 1), first = this.way.get(end);
		int dx = first.x() - before.x(), dz = first.z() - before.z();
		if (dx == 0 && dz == 0) return end;
		while (end + 1 < this.way.size()) {
			HarbourPlan.Node a = this.way.get(end), b = this.way.get(end + 1);
			if (b.x() - a.x() != dx || b.z() - a.z() != dz || a.quarter() != b.quarter()) break;
			end++;
		}
		return end;
	}
}
