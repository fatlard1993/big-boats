package justfatlard.big_boats.fleet;

import java.util.List;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pvp_dimensions.api.ArenaGame;
import justfatlard.pvp_dimensions.api.GameRun;
import justfatlard.pvp_dimensions.arena.Arena;
import justfatlard.pvp_dimensions.arena.Arenas;
import justfatlard.pvp_dimensions.arena.Games;
import justfatlard.pvp_dimensions.preset.Preset;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;

/**
 * A fleet battle in a real arena, on the ocean its preset asks for: both ships launched afloat on
 * open sea at each team's own end, the sailor set down on their own deck, and the same with the
 * two-masted ships.
 */
public final class FleetAtSea implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			for (String size : List.of("small", "large")) {
				server.runOnServer(s -> {
					ArenaGame game = Games.game(FleetBattle.ID);
					check(game != null, "the fleet battle is not among the games: " + Games.games());
					Preset preset = Games.kind(game);
					check("minecraft:ocean".equals(preset.biome), "the fleet battle's preset is not played at sea: " + preset.biome);
					preset.waitingRoom = false;
					preset.settings.put(FleetBattle.SIZE.key(), size);
					Arenas.Pending pending = Arenas.start(s, connection.getServerPlayer(), "fleet-at-sea-" + size, preset,
						new Arenas.Start(Arenas.Invite.NOBODY, List.of(), false, true), complaint -> {
							throw new AssertionError("the arena would not start: " + complaint);
						});
					check(pending != null, "no arena");
				});
				server.waitFor(s -> {
					Arena arena = arena(s);
					return arena != null && arena.phase == Arena.Phase.LIVE && connection.getServerPlayer().level().dimension().equals(arena.dimension);
				}, 2400);
				context.waitTicks(40);
				server.runOnServer(s -> {
					ServerPlayer player = connection.getServerPlayer();
					GameRun run = GameRun.of(player);
					check(run != null, "the sailor is not in the battle");
					check(arena(s).closesAt == 0, "the " + size + " battle ended as it began");
					for (int team = 0; team < 2; team++) {
						MultiBlockShipEntity ship = FleetBattle.shipOf(run, team);
						check(ship != null, "the " + run.teamName(team) + " " + size + " ship was not launched");
						afloat(run.level(), ship, size + " " + run.teamName(team));
						BlockPos start = run.start(team);
						check(ship.getHelmBlockPos().distManhattan(start) < run.width() / 4,
							"the " + run.teamName(team) + " ship is not at her own end: helm " + ship.getHelmBlockPos() + ", team's ground " + start);
					}
					MultiBlockShipEntity mine = FleetBattle.shipOf(run, run.team(player));
					check(player.blockPosition().distManhattan(mine.getHelmBlockPos()) <= 12,
						"the sailor was not set down on their own deck: at " + player.blockPosition() + ", helm " + mine.getHelmBlockPos());
					Arenas.end(s, arena(s), "the test is done");
				});
				server.waitFor(s -> arena(s) == null, 400);
			}
		}
	}

	/** Every block of her keel has open water under it: launched on the sea, not aground on a pad or the bottom. */
	private static void afloat(ServerLevel level, MultiBlockShipEntity ship, String which) {
		List<BlockPos> blocks = ship.getDockedBlockPositions();
		check(!blocks.isEmpty(), "the " + which + " ship has no blocks in port");
		int keel = blocks.stream().mapToInt(BlockPos::getY).min().orElseThrow();
		for (BlockPos pos : blocks) {
			if (pos.getY() != keel) continue;
			check(level.getFluidState(pos.below()).is(FluidTags.WATER), "the " + which + " ship is aground: " + level.getBlockState(pos.below()) + " under " + pos);
		}
	}

	private static Arena arena(MinecraftServer server) {
		List<Arena> running = Arenas.running(server);
		return running.isEmpty() ? null : running.getFirst();
	}

	private static void check(boolean holds, String otherwise) {
		if (!holds) throw new AssertionError(otherwise);
	}
}
