package justfatlard.big_boats.ship;

import justfatlard.big_boats.BigBoats;
import justfatlard.pandorical.api.KeybindApi;
import justfatlard.pandorical.api.PandoricalApi;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The pilot's two views: pulled back behind the ship to see all of her, or at the helm, seeing
 * what the helmsman sees. A key switches between them while steering, and the choice holds for
 * the next helm taken.
 */
public final class HelmView {
	private HelmView() {}

	private static final String KEY = BigBoats.MOD_ID + ":helm_view";

	/** Who would rather steer from the helm. Kept until the server stops. */
	private static final Set<UUID> AT_THE_HELM = ConcurrentHashMap.newKeySet();

	public static void register() {
		PandoricalApi.keybinds().register(KEY, KeybindApi.letter('Y'), "Ship: helm view or behind", HelmView::toggle);
		PandoricalApi.keybinds().bindByDefault(KEY);
	}

	public static boolean atTheHelm(ServerPlayer player) {
		return AT_THE_HELM.contains(player.getUUID());
	}

	private static void toggle(ServerPlayer player) {
		if (!(player.getVehicle() instanceof MultiBlockShipEntity ship) || ship.getFirstPassenger() != player) return;
		boolean helm = !AT_THE_HELM.remove(player.getUUID());
		if (helm) AT_THE_HELM.add(player.getUUID());
		ship.applyPilotingCameraHints(player);
		player.sendSystemMessage(Component.translatable(helm ? "big-boats.ship.view_helm" : "big-boats.ship.view_behind")
			.withStyle(ChatFormatting.GOLD), true);
	}
}
