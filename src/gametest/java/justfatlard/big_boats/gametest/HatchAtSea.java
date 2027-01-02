package justfatlard.big_boats.gametest;

import java.util.ArrayList;
import java.util.List;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.sea.Hold;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.moredoor.TrapSwings;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A deck hatch of six trapdoors, opened after she was christened and sailed standing open, still shuts
 * as one piece over the hole it came from; each of its trapdoors turns by itself at sea; and trapdoors
 * hung to slide still slide where she docks. She sails and lands with as many as she had.
 */
public final class HatchAtSea implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			var connection = world.getConnection();
			connection.waitForChunksRender();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamemode spectator @a");

			BlockPos origin = server.computeOnServer(s -> connection.getServerPlayer().blockPosition());
			int x = origin.getX(), deck = origin.getY(), z = origin.getZ();
			int top = deck + 1;
			fill(server, x - 30, deck - 4, z - 30, x + 30, deck - 1, z + 30, "minecraft:water");
			fill(server, x - 30, deck, z - 30, x + 30, deck + 12, z + 30, "minecraft:air");
			fill(server, x - 2, deck, z - 4, x + 2, deck, z + 4, "minecraft:oak_planks");
			fill(server, x - 1, top, z - 4, x + 1, top + 1, z - 4, "minecraft:spruce_planks");
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 3, z - 4));

			BlockPos hinge = new BlockPos(x - 1, deck, z + 1);
			List<BlockPos> lying = new ArrayList<>(), upright = new ArrayList<>();
			for (int c = 0; c < 2; c++) {
				for (int d = 0; d < 3; d++) {
					lying.add(hinge.offset(c, 0, d));
					upright.add(hinge.offset(c, d, 0));
				}
			}
			List<BlockPos> sliding = List.of(new BlockPos(x + 2, top, z + 1), new BlockPos(x + 2, top, z + 2));
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				BlockState oak = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.SOUTH);
				BlockState spruce = Blocks.SPRUCE_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.SOUTH);
				for (BlockPos pos : lying) level.setBlock(pos, oak, Block.UPDATE_CLIENTS);
				for (BlockPos pos : sliding) {
					level.setBlock(pos, spruce, Block.UPDATE_CLIENTS);
					TrapSwings.get(level).setSlide(pos, Direction.NORTH);
				}
			});

			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x, deck + 10, z - 2));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");
			server.runCommand("tp @a %d %d %d".formatted(x, top, z - 2));
			context.waitTicks(5);
			server.runOnServer(s -> use(connection.getServerPlayer(), lying.getFirst()));
			context.waitTicks(40);
			server.runOnServer(s -> stands(s.overworld(), origin, upright, true, "the hatch, opened at her mooring,"));

			server.runOnServer(s -> {
				MultiBlockShipEntity ship = ship(s, origin);
				check(ship.tryMount(connection.getServerPlayer()), "the ship takes no pilot");
				ship.undock();
				var cow = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
				cow.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
				s.overworld().addFreshEntity(cow);
				check(cow.startRiding(ship, true, false), "no second rider to keep her sailing");
				connection.getServerPlayer().stopRiding();
			});
			context.waitTicks(10);
			server.runCommand("tp @a %d %d %d".formatted(x, top, z - 2));
			context.waitTicks(5);
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				MultiBlockShipEntity ship = ship(s, origin);
				check(!ship.isDocked(), "she never cast off");
				long aboard = ship.getBlocks().stream().filter(block -> block.blockState().is(Blocks.OAK_TRAPDOOR)).count();
				check(aboard == 6, "she sails with " + aboard + " trapdoors of a hatch of six");
				check(TrapSwings.get(level).standing().isEmpty(), "the open hatch is still kept at the mooring");
				check(TrapSwings.get(level).slideOf(sliding.getFirst()) == null, "the slide stayed behind at the mooring");
				Hold hold = ship.getHold();
				RelativeBlockPos one = aboard(ship, upright.getLast()), other = aboard(ship, upright.getFirst());
				hold.use(connection.getServerPlayer(), one);
				check(!open(level, hold.virtual(one)), "a trapdoor of the hatch does not turn at sea");
				check(open(level, hold.virtual(other)), "one trapdoor turned at sea took another with it");
				hold.use(connection.getServerPlayer(), one);
				check(open(level, hold.virtual(one)), "a trapdoor turned at sea does not turn back");
				ship.getPassengers().forEach(net.minecraft.world.entity.Entity::stopRiding);
			});
			context.waitTicks(20);

			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				check(ship(s, origin).isDocked(), "she never docked");
				stands(level, origin, upright, true, "the hatch, sailed open and docked,");
				for (BlockPos pos : sliding) check(TrapSwings.get(level).slideOf(pos) == Direction.NORTH, "a sliding trapdoor came ashore sliding " + TrapSwings.get(level).slideOf(pos));
				s.overworld().getEntitiesOfClass(net.minecraft.world.entity.animal.cow.Cow.class, new AABB(origin).inflate(32)).forEach(net.minecraft.world.entity.Entity::discard);
				use(connection.getServerPlayer(), upright.getLast());
			});
			context.waitTicks(40);
			server.runOnServer(s -> stands(s.overworld(), origin, lying, false, "the hatch, shut where she docked,"));
			System.out.println("[big-boats test] a hatch sailed open and shut as one where she docked");
		}
	}

	private static void use(ServerPlayer player, BlockPos pos) {
		player.gameMode.useItemOn(player, player.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND,
			new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
	}

	/** Exactly these, and every one of them open or shut. */
	private static void stands(ServerLevel level, BlockPos origin, List<BlockPos> squares, boolean open, String what) {
		List<BlockPos> found = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-8, -3, -8), origin.offset(8, 8, 8))) {
			if (level.getBlockState(pos).is(Blocks.OAK_TRAPDOOR)) found.add(pos.immutable());
		}
		check(found.size() == squares.size() && found.containsAll(squares), what + " is at " + found + ", not " + squares);
		for (BlockPos pos : squares) check(open(level, pos) == open, what + " is " + (open ? "shut" : "open") + " at " + pos);
	}

	private static boolean open(ServerLevel level, BlockPos pos) {
		return level.getBlockState(pos).getValue(TrapDoorBlock.OPEN);
	}

	private static MultiBlockShipEntity ship(MinecraftServer s, BlockPos origin) {
		var ships = s.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(origin).inflate(32));
		check(!ships.isEmpty(), "no ship: the scene never christened");
		return ships.get(0);
	}

	private static RelativeBlockPos aboard(MultiBlockShipEntity ship, BlockPos world) {
		BlockPos helm = ship.getHelmBlockPos();
		return new RelativeBlockPos(world.getX() - helm.getX(), world.getY() - helm.getY(), world.getZ() - helm.getZ());
	}

	private static void check(boolean ok, String complaint) {
		if (!ok) throw new AssertionError(complaint);
	}

	/** In slabs, since /fill stops at 32768 blocks. */
	private void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		int area = (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int slab = Math.max(1, 32768 / Math.max(1, area));
		for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y += slab) {
			server.runCommand("fill %d %d %d %d %d %d %s".formatted(x1, y, z1, x2, Math.min(Math.max(y1, y2), y + slab - 1), z2, block));
		}
	}
}
