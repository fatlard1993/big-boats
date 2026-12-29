package justfatlard.big_boats.gametest;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.sea.Hold;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.moredoor.DoorLocks;
import justfatlard.moredoor.DoorSwings;
import justfatlard.moredoor.Swing;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

/**
 * A cabin door MoreDoor has locked opens at sea to its owner and nobody else, and is locked to them
 * again where she docks; a door hung to slide still slides there, and an unlocked one is anybody's.
 */
public final class LockedDoorAtSea implements FabricClientGameTest {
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
			fill(server, x - 2, deck, z - 4, x + 2, deck, z + 3, "minecraft:oak_planks");
			fill(server, x - 1, top, z - 4, x + 1, top + 1, z - 4, "minecraft:spruce_planks");
			server.runCommand("setblock %d %d %d big-boats-justfatlard:helm".formatted(x, deck + 3, z - 4));

			// Not in line with each other, so neither joins the other into one door.
			BlockPos lockedAt = new BlockPos(x + 1, top, z);
			BlockPos openToAll = new BlockPos(x - 1, top, z + 2);
			UUID owner = UUID.randomUUID();
			server.runOnServer(s -> {
				ServerLevel level = s.overworld();
				place(level, lockedAt);
				place(level, openToAll);
				DoorLocks.get(level).lock(FakePlayer.get(level, new GameProfile(owner, "Owner")), level, lockedAt, level.getBlockState(lockedAt));
				DoorSwings.get(level).setSetting(level, openToAll, Swing.SLIDE_LEFT);
			});

			server.runCommand("summon big-boats-justfatlard:christening_bottle %d %d %d {Motion:[0.0,-0.4,0.0]}".formatted(x, deck + 10, z - 2));
			context.waitTicks(60);
			server.runCommand("gamemode survival @a");
			for (int voyage = 1; voyage <= 2; voyage++) {
				String when = " on voyage " + voyage;
				server.runOnServer(s -> {
					MultiBlockShipEntity ship = ship(s, origin);
					check(ship.tryMount(connection.getServerPlayer()), "the ship takes no pilot" + when);
					ship.undock();
					var cow = EntityTypes.COW.create(s.overworld(), EntitySpawnReason.COMMAND);
					cow.snapTo(ship.getX(), ship.getY(), ship.getZ(), 0, 0);
					s.overworld().addFreshEntity(cow);
					check(cow.startRiding(ship, true, false), "no second rider to keep her sailing" + when);
					connection.getServerPlayer().stopRiding();
				});
				context.waitTicks(10);
				server.runCommand("tp @a %d %d %d".formatted(x, top, z - 2));
				context.waitTicks(5);

				server.runOnServer(s -> {
					ServerLevel level = s.overworld();
					MultiBlockShipEntity ship = ship(s, origin);
					check(!ship.isDocked(), "she never cast off" + when);
					Hold hold = ship.getHold();
					ServerPlayer stranger = connection.getServerPlayer();
					FakePlayer owning = FakePlayer.get(level, new GameProfile(owner, "Owner"));
					RelativeBlockPos locked = aboard(ship, lockedAt);
					hold.use(stranger, locked);
					check(!open(level, hold.virtual(locked)), "a stranger opened the locked door at sea" + when);
					hold.use(owning, locked);
					check(open(level, hold.virtual(locked)), "its owner could not open the locked door at sea" + when);
					hold.use(owning, locked);
					check(!open(level, hold.virtual(locked)), "its owner could not shut it again" + when);
					RelativeBlockPos free = aboard(ship, openToAll);
					hold.use(stranger, free);
					check(open(level, hold.virtual(free)), "the unlocked door did not open at sea" + when);
					hold.use(stranger, free);
					check(DoorLocks.get(level).lockAt(lockedAt) == null, "the lock stayed behind at the mooring" + when);
					ship.getPassengers().forEach(net.minecraft.world.entity.Entity::stopRiding);
				});
				context.waitTicks(20);

				server.runOnServer(s -> {
					ServerLevel level = s.overworld();
					check(ship(s, origin).isDocked(), "she never docked" + when);
					check(level.getBlockState(lockedAt).is(Blocks.OAK_DOOR), "the locked door is not back where she docked" + when);
					DoorLocks.Lock lock = DoorLocks.get(level).lockAt(lockedAt);
					check(lock != null && lock.owner().equals(owner), "the door came ashore locked to " + (lock == null ? "nobody" : lock.ownerName()) + when);
					check(DoorLocks.get(level).refuses(connection.getServerPlayer(), level, lockedAt, level.getBlockState(lockedAt)), "a stranger is let in ashore" + when);
					check(DoorLocks.get(level).lockAt(openToAll) == null, "the unlocked door came ashore locked" + when);
					Swing hung = DoorSwings.get(level).settingOf(openToAll, level.getBlockState(openToAll));
					check(hung == Swing.SLIDE_LEFT, "the sliding door came ashore hung as " + hung + when);
					s.overworld().getEntitiesOfClass(net.minecraft.world.entity.animal.cow.Cow.class, new AABB(origin).inflate(32)).forEach(net.minecraft.world.entity.Entity::discard);
				});
			}
		}
	}

	private static void place(ServerLevel level, BlockPos foot) {
		var door = Blocks.OAK_DOOR.defaultBlockState();
		level.setBlock(foot, door, Block.UPDATE_CLIENTS);
		level.setBlock(foot.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
	}

	private static boolean open(ServerLevel level, BlockPos pos) {
		return level.getBlockState(pos).getValue(DoorBlock.OPEN);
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
