package justfatlard.big_boats.helm;

import justfatlard.big_boats.ship.MultiBlockShipEntity;

/**
 * Who steers a ship whose helm a mob has ({@link Helm#take}). It says only what the throttle and the
 * wheel do; what she may not sail through, she refuses whatever the orders.
 */
@FunctionalInterface
public interface Pilot {
	/** Asked every tick she is at sea. It may moor her ({@link MultiBlockShipEntity#moor}) instead of answering. */
	Orders orders(MultiBlockShipEntity ship);

	/** Takes the way off her as fast as she can. */
	static Orders stop(MultiBlockShipEntity ship) {
		return new Orders(Throttle.toward(ship, 0), 0);
	}

	/** Her helmsman is gone from the helm, dead, dragged off or removed, and she has been moored where she was. */
	default void relieved(MultiBlockShipEntity ship) {}
}
