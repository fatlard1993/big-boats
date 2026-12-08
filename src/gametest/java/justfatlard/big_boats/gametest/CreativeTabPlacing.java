package justfatlard.big_boats.gametest;

import justfatlard.big_boats.BigBoats;
import justfatlard.pandorical.gametest.CreativePlacing;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Items;

/**
 * The helm and the christening bottle sit in Tools and Utilities straight after the bamboo chest
 * raft, the last of vanilla's boats: not in a tab of their own, and not at the end of a tab.
 */
public final class CreativeTabPlacing implements FabricClientGameTest {
	private static final String MOD_ID = "big-boats-justfatlard";

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, MOD_ID, session -> {
			CreativePlacing.check(session, MOD_ID)
				.after(CreativeModeTabs.TOOLS_AND_UTILITIES, Items.BAMBOO_CHEST_RAFT, BigBoats.HELM_ITEM, BigBoats.CHRISTENING_BOTTLE)
				.verify();
		});
		System.out.println("[big-boats test] PASSED CreativeTabPlacing");
	}
}
