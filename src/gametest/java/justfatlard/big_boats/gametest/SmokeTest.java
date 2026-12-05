package justfatlard.big_boats.gametest;

import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * This mod loads, its mixins bind, and a world comes up with it installed.
 *
 * <p>The other tests here build their own worlds and never asked whether the mod was loaded at
 * all, so a test set that had lost its mod would still have passed. {@link Smoke#run} fails if it
 * is missing. Anything worth watching this mod do with a player in hand belongs in its body.
 */
public final class SmokeTest implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, "big-boats-justfatlard");
	}
}
