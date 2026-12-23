package justfatlard.big_boats.helm;

import java.util.UUID;
import java.util.function.Supplier;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipPose;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A ship sailed by any mob: a golem, a villager captain, a pillager. Nothing here asks for a program,
 * an owner or a player.
 *
 * <pre>{@code
 * Christening.launch(level, helmPos, ship -> {});              // a built structure becomes a ship
 * Component refused = Helm.take(ship, captain, null, Helm.sailTo(() -> prey.position(), 12));
 * }</pre>
 *
 * <p>With a mob at the helm she stops at everything but water and what grows wild in it: her Ram is
 * not used, and nothing is knocked loose or broken but sea plants.
 */
public final class Helm {
	private Helm() {}

	/**
	 * Puts this mob at the helm and casts off.
	 *
	 * @param rights whose rights to the ship it sails with, null for nobody's: then only a ship with no
	 *               lock, or an unlocked one
	 * @return why not, or null when she is under way
	 */
	public static @Nullable Component take(MultiBlockShipEntity ship, LivingEntity helmsman, @Nullable UUID rights, Pilot pilot) {
		return ship.takeHelm(helmsman, rights, pilot);
	}

	/** Moors her in the nearest clear water and lets the helmsman off onto the deck. False if there is none near. */
	public static boolean leave(MultiBlockShipEntity ship) {
		ShipPose mooring = Lookout.mooringNear(ship, ship.pose(), 6);
		if (mooring == null) return false;
		ship.moor(mooring);
		return true;
	}

	/**
	 * A pilot that finds its own way over water to wherever {@code target} says, and again whenever that
	 * moves, stopping {@code keepOff} blocks short. A null target holds her where she is.
	 */
	public static Pilot sailTo(Supplier<@Nullable Vec3> target, double keepOff) {
		return new Passage(target, () -> keepOff);
	}
}
