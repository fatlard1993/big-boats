package justfatlard.big_boats;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.api.MapMarker;
import justfatlard.pandorical.api.PandoricalApi;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;

/**
 * Every ship somebody is near enough to have loaded, by her name, on every map that reads Pandorical's
 * markers: the minimap among them. A ship far from everyone is not in memory and not marked. Its own
 * class, since it names types a Pandorical before 15.47.0 lacks.
 */
public final class ShipMarkers {
	public static final String KIND = BigBoats.MOD_ID + ":ship";

	private ShipMarkers() {}

	static void register() {
		PandoricalApi.maps().markers(new MapMarker.Kind(KIND, "Ships", 0xFFC8955A, null), ShipMarkers::ships);
	}

	private static List<MapMarker> ships(MinecraftServer server) {
		List<MapMarker> out = new ArrayList<>();
		for (ServerLevel level : server.getAllLevels()) {
			for (MultiBlockShipEntity ship : level.getEntities(BigBoats.MULTI_BLOCK_SHIP_ENTITY_TYPE, ship -> !ship.isRemoved())) {
				out.add(MapMarker.at(KIND, ship.getUUID().toString(), level.dimension(), (int) Math.floor(ship.getX()),
					(int) Math.floor(ship.getZ()), ship.hasShipName() ? ship.getShipName() : "A ship"));
			}
		}
		return out;
	}
}
