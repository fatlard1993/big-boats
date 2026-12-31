package justfatlard.big_boats.gametest;

import java.util.List;
import justfatlard.big_boats.BigBoats;
import justfatlard.pandorical.gametest.CreativePlacing;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Items;

/**
 * This mod loads, its mixins bind, and a world comes up with it installed.
 *
 * <p>The other tests here build their own worlds and never asked whether the mod was loaded at
 * all, so a test set that had lost its mod would still have passed. {@link Smoke#run} fails if it
 * is missing. Anything worth watching this mod do with a player in hand belongs in its body.
 */
public final class SmokeTest implements FabricClientGameTest {
	private static final String MOD_ID = "big-boats-justfatlard";

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, "big-boats-justfatlard", session -> {
			CreativePlacing.check(session, MOD_ID)
				.after(CreativeModeTabs.TOOLS_AND_UTILITIES, Items.BAMBOO_CHEST_RAFT, BigBoats.HELM_ITEM, BigBoats.CHRISTENING_BOTTLE)
				.verify();
			// At the full level: binding a breeze rod into a helm is composed on the client from wood and air.
			composed(context, "windborne", 2, "the windborne helm's binding");
		});
	}

	/** A composed sound has to load, keep its pattern, and name only sounds the game has. */
	private static void composed(ClientGameTestContext context, String name, int steps, String what) {
		// Pandorical's client classes are not on this test's compile path, so it is asked by name.
		var id = Identifier.fromNamespaceAndPath("big-boats-justfatlard", name);
		Object composed = context.computeOnClient(client -> call(strands(), null, "composed", id));
		if (composed == null) throw new AssertionError(what + " was not loaded as a composed sound");
		List<?> pattern = (List<?>) call(composed.getClass(), composed, "pattern");
		if (pattern.size() != steps) throw new AssertionError(what + " lost its pattern: " + pattern);
		for (Object named : (List<?>) call(composed.getClass(), composed, "sounds")) {
			if (context.computeOnClient(client -> client.getSoundManager().getSoundEvent((Identifier) named)) == null) {
				throw new AssertionError(what + " names " + named + ", which the game has no sound for");
			}
		}
	}

	private static Class<?> strands() {
		try {
			return Class.forName("justfatlard.pandorical.client.ambience.Strands");
		} catch (ClassNotFoundException e) {
			throw new AssertionError("Pandorical has no Strands to ask for composed sounds", e);
		}
	}

	private static Object call(Class<?> type, Object on, String method, Object... args) {
		try {
			for (var each : type.getMethods()) {
				if (each.getName().equals(method) && each.getParameterCount() == args.length) return each.invoke(on, args);
			}
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not ask Pandorical's " + type.getSimpleName() + "." + method, e);
		}
		throw new AssertionError("Pandorical's " + type.getSimpleName() + " has no " + method);
	}
}
