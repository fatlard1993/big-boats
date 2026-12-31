package justfatlard.big_boats.gametest;

import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** A passenger standing on a flying ship is on her boards once she docks though the server stalls for a moment before and after. Apart from {@link SetDownInTheSky} because a stall is counted by the clock. */
public final class SetDownByAHitch implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		SetDownInTheSky.voyages(context, false, 1, () -> {
			try {
				Thread.sleep(1500);
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		}, SetDownInTheSky.Doing.HITCHING);
	}
}
