package justfatlard.big_boats.gametest;

import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.util.PlayerInputStorage;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A ship with a plain helm sails through a grove of chorus as if it were not there: thicker across her
 * bow than the terrain she may knock loose in one move, and with none of her speed gone, and the same of
 * sculk veins and whatever else grows over rock or hangs from it. One planted on
 * her deck sails with her, and one she comes to rest in does not cost her any of her own blocks.
 */
public final class ThroughChorus implements FabricClientGameTest {
	private static final int HALF = 2, RUN = 60;
	/** Written without telling the blocks beside it, so a wall of chorus stands as it is put. */
	private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamemode spectator @a");
			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition()).above(30);
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			server.runCommand("tp @a %d %d %d".formatted(x, deck + 3, z));
			server.runCommand("fill %d %d %d %d %d %d minecraft:oak_planks hollow".formatted(x - HALF, deck, z - HALF, x + HALF, deck + 4, z + HALF));
			server.runCommand("fill %d %d %d %d %d %d minecraft:air".formatted(x - HALF, deck + 4, z - HALF, x + HALF, deck + 4, z + HALF));
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm[windborne=true]".formatted(x, deck + 1, z));
			server.runCommand("setblock %d %d %d minecraft:end_stone".formatted(x + 1, deck + 1, z + 1));
			server.runCommand("setblock %d %d %d minecraft:chorus_plant[down=true]".formatted(x + 1, deck + 2, z + 1));
			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x - 1, deck + 10, z - 1));
			context.waitTicks(60);
			int blocks = server.computeOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.tryMount(connection.getServerPlayer()), "the ship takes her pilot");
				ship.undock();
				check(!ship.isDocked(), "she casts off");
				check(chorusAboard(ship) == 1, "the chorus planted on her deck is part of her");
				return ship.getBlocks().size();
			});

			Vec3 from = at(server, origin);
			hold(context, server, connection, FORWARD, RUN);
			Vec3 way = at(server, origin).subtract(from);
			check(way.horizontalDistance() > 5, "the test cannot sail her in the open: she went " + way);
			hold(context, server, connection, Input.EMPTY, 80);

			Direction ahead = Direction.getApproximateNearest(way.x, 0, way.z), side = ahead.getClockWise();
			for (boolean chorus : new boolean[] {true, false}) {
				Vec3 before = at(server, origin);
				int grove = server.computeOnServer(s -> {
					BlockPos bow = BlockPos.containing(before).atY(deck).relative(ahead, HALF + 3);
					int planted = 0;
					for (int on = 0; on < 3; on++) for (int across = -HALF - 2; across <= HALF + 2; across++) {
						BlockPos foot = bow.relative(ahead, on).relative(side, across);
						s.overworld().setBlock(foot.below(), Blocks.END_STONE.defaultBlockState(), QUIET);
						for (int up = 0; up < 5; up++) {
							BlockState growth = !chorus ? OTHER_GROWTH.get(planted % OTHER_GROWTH.size())
								: (up == 4 ? Blocks.CHORUS_FLOWER : Blocks.CHORUS_PLANT).defaultBlockState();
							s.overworld().setBlock(foot.above(up), growth, QUIET);
							planted++;
						}
					}
					return planted;
				});
				String what = chorus ? "chorus" : "sculk veins and the like";
				hold(context, server, connection, FORWARD, RUN);
				double sailed = at(server, origin).subtract(before).horizontalDistance();
				System.out.println("[big-boats test] in the open she sails " + way.horizontalDistance() + ", through " + grove + " " + what + " " + sailed);
				check(sailed > way.horizontalDistance() * 0.85, what + " held her up: she sailed " + sailed + " where she sails " + way.horizontalDistance() + " in the open");
				hold(context, server, connection, Input.EMPTY, 80);
			}
			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.getBlocks().size() == blocks && chorusAboard(ship) == 1, "she lost blocks on the way");
				BlockPos helm = ship.getHelmBlockPos();
				for (BlockPos pos : BlockPos.betweenClosed(helm.offset(-HALF - 1, -1, -HALF - 1), helm.offset(HALF + 1, 2, HALF + 1))) {
					if (s.overworld().getBlockState(pos).isAir()) s.overworld().setBlock(pos, Blocks.CHORUS_PLANT.defaultBlockState(), QUIET);
				}
				connection.getServerPlayer().stopRiding();
				if (!ship.isDocked()) ship.dock();
				check(ship.isDocked(), "she docks among chorus");
				check(ship.getDockedBlockPositions().size() == blocks, "docking among chorus cost her blocks: " + ship.getDockedBlockPositions().size() + " of " + blocks + " were set down");
			});
		}
	}

	private static final List<BlockState> OTHER_GROWTH = List.of(
		Blocks.SCULK_VEIN.defaultBlockState().setValue(BlockStateProperties.DOWN, true), Blocks.RESIN_CLUMP.defaultBlockState().setValue(BlockStateProperties.DOWN, true),
		Blocks.GLOW_LICHEN.defaultBlockState().setValue(BlockStateProperties.DOWN, true), Blocks.HANGING_ROOTS.defaultBlockState(), Blocks.PALE_HANGING_MOSS.defaultBlockState(),
		Blocks.CAVE_VINES.defaultBlockState(), Blocks.WEEPING_VINES.defaultBlockState(), Blocks.TWISTING_VINES.defaultBlockState(), Blocks.SPORE_BLOSSOM.defaultBlockState(),
		Blocks.BROWN_MUSHROOM.defaultBlockState());

	private static final Input FORWARD = new Input(true, false, false, false, false, false, false);

	private static long chorusAboard(MultiBlockShipEntity ship) {
		return ship.getBlocks().stream().filter(block -> block.blockState().is(Blocks.CHORUS_PLANT)).count();
	}

	private static Vec3 at(TestServerContext server, BlockPos origin) {
		return server.computeOnServer(s -> new Vec3(ship(s, origin).getHelmX(), ship(s, origin).getY(), ship(s, origin).getHelmZ()));
	}

	/** The pilot holding these keys for a while, set every tick so the client's own idle input cannot undo it. */
	private static void hold(ClientGameTestContext context, TestServerContext server, TestServerConnection connection,
			Input input, int ticks) {
		for (int tick = 0; tick < ticks; tick++) {
			server.runOnServer(s -> PlayerInputStorage.setInput(connection.getServerPlayer().getUUID(), input));
			context.waitTick();
		}
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos origin) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(250));
		check(!ships.isEmpty(), "no ship: the scene never christened");
		return ships.get(0);
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}
}
