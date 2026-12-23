package justfatlard.big_boats.helm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipPose;
import net.minecraft.world.phys.Vec3;

/** Getting a ship out of the mooring she lies in, or into one: the way worked out a little each tick, then sailed. */
public final class Harbour {
	public enum Status { WORKING, FOUND, NONE }

	private final HarbourPlan plan;
	private final boolean leaving;
	private final double height;
	private HarbourRun run;

	private Harbour(MultiBlockShipEntity ship, ShipPose mooring, boolean leaving) {
		this.plan = new HarbourPlan(ship, mooring);
		this.leaving = leaving;
		this.height = mooring.helmY();
	}

	/** From where she lies out to water with room to turn. */
	public static Harbour leaving(MultiBlockShipEntity ship) {
		return new Harbour(ship, ship.pose(), true);
	}

	/** Into this mooring from water with room to turn, which {@link #mouth} says where to find. */
	public static Harbour entering(MultiBlockShipEntity ship, ShipPose mooring) {
		return new Harbour(ship, mooring, false);
	}

	public boolean isLeaving() {
		return this.leaving;
	}

	public Status status() {
		return switch (this.plan.status()) {
			case WORKING -> Status.WORKING;
			case FOUND -> Status.FOUND;
			case NONE -> Status.NONE;
		};
	}

	/** A tick's work on finding the way. */
	public Status work() {
		this.plan.work();
		return this.status();
	}

	/** Where the way meets open water. Only once found. */
	public Vec3 mouth() {
		HarbourPlan.Node mouth = this.plan.wayOut().getLast();
		return new Vec3(mouth.x(), 0, mouth.z());
	}

	/** Sails it, a tick at a time. Only once found, and for a way in only from its {@link #mouth}. */
	public Orders orders(MultiBlockShipEntity ship) {
		return this.run().orders(ship);
	}

	public boolean done() {
		return this.run().done();
	}

	/** Whether something has kept her from the next step of it for this many ticks. */
	public boolean heldUp(int ticks) {
		return this.run().waited() > ticks;
	}

	private HarbourRun run() {
		if (this.run == null) {
			List<HarbourPlan.Node> way = new ArrayList<>(this.plan.wayOut());
			if (!this.leaving) Collections.reverse(way);
			this.run = new HarbourRun(way, this.height);
		}
		return this.run;
	}
}
