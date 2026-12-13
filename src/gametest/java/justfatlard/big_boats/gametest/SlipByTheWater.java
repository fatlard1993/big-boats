package justfatlard.big_boats.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import justfatlard.big_boats.BigBoats;
import justfatlard.big_boats.integration.BoatwrightsSlip;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.village_builder.building.StructureEntry;
import justfatlard.village_builder.village.VillageData;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A village by the water can build the boatwright's slip, and the boat moored at it is a real ship
 * that a player can take and sail away; a village with no shore is never offered one, and a village
 * has one at most.
 *
 * <p>Through Village Builder's own entry and placement: its site finder answers nothing on dry
 * ground, and, once a pond is dug beside the village, names the nearest shore; the slip then goes up
 * there, and on the next tick the boat drawn into it is christened as a ship. Every failure is
 * gathered and reported together, so one run shows each thing that is wrong.
 */
public final class SlipByTheWater implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, BigBoats.MOD_ID, session -> {
			if (!FabricLoader.getInstance().isModLoaded("village-builder")) {
				throw new AssertionError("village-builder is not loaded beside the mod: the slip is not tested");
			}
			List<String> failures = new ArrayList<>();
			BlockPos[] standing = new BlockPos[1];
			// The player is the server's, and only to be asked on its thread.
			session.onServer(server -> standing[0] = session.player().blockPosition());
			BlockPos center = standing[0];
			load(session, center.offset(-48, 0, -48), center.offset(48, 0, 48));

			BlockPos[] origin = new BlockPos[1];
			int[] ground = new int[1];
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				StructureEntry entry = entry();
				check(failures, entry.planProvider() != null && entry.siteFinder() != null, "the slip does not choose its own site");

				// Away from the water: never offered, and never built even if asked.
				check(failures, entry.siteFinder().findSite(level, center, level.getRandom()) == null,
					"a village with no water near it was offered a slip");
				check(failures, !justfatlard.village_builder.Main.BUILDING_MANAGER.placeBuildPlan(level, center,
					entry.planProvider(), "plains", entry.clearanceSize(), center, true),
					"a slip was built on dry ground");

				// A pond east of the village, three deep, fifteen by seventeen.
				ground[0] = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + 16, center.getZ()) - 1;
				int g = ground[0];
				for (BlockPos pos : BlockPos.betweenClosed(
						new BlockPos(center.getX() + 10, g - 2, center.getZ() - 8),
						new BlockPos(center.getX() + 24, g, center.getZ() + 8))) {
					level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3);
				}
				for (BlockPos pos : BlockPos.betweenClosed(
						new BlockPos(center.getX() + 9, g + 1, center.getZ() - 9),
						new BlockPos(center.getX() + 25, g + 7, center.getZ() + 9))) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
				}

				origin[0] = entry.siteFinder().findSite(level, center, level.getRandom());
				check(failures, origin[0] != null, "a village beside a pond was not offered a slip");
				if (origin[0] != null) {
					check(failures, justfatlard.village_builder.Main.BUILDING_MANAGER.placeBuildPlan(level, origin[0],
						entry.planProvider(), "plains", entry.clearanceSize(), center, true),
						"Village Builder could not build the slip");
				}
			});
			// She is launched once her hull is standing, at the end of a tick.
			session.waitTicks(5);

			UUID[] shipId = new UUID[1];
			session.onServer(server -> {
				if (origin[0] == null) return;
				ServerLevel level = server.overworld();
				BlockPos at = origin[0];
				boolean workbench = false, stores = false;
				int deckOverWater = 0;
				for (BlockPos pos : BlockPos.betweenClosed(at.offset(-2, -2, -2), at.offset(12, 20, 12))) {
					if (level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) workbench = true;
					if (level.getBlockState(pos).is(Blocks.OAK_PLANKS) && level.getBlockState(pos.below()).is(Blocks.WATER)) deckOverWater++;
					if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest && chest.getLootTable() != null
							&& chest.getLootTable().identifier().equals(BoatwrightsSlip.STORES)) {
						stores = true;
					}
				}
				check(failures, workbench, "the slip has no boatwright's workbench");
				check(failures, stores, "the slip has no chest of the boatwright's stores");
				check(failures, deckOverWater >= 20, "the slip's jetty and boat are not over the water ("
					+ deckOverWater + " planks over it)");

				List<MultiBlockShipEntity> ships = ships(server, at);
				check(failures, ships.size() == 1, "the slip has " + ships.size() + " ships moored at it, not one");
				if (ships.size() != 1) return;
				MultiBlockShipEntity ship = ships.get(0);
				check(failures, ship.getType() == BigBoats.MULTI_BLOCK_SHIP_ENTITY_TYPE, "the boat is not a Big Boats ship");
				check(failures, ship.isDocked(), "the boat is not moored, her blocks standing");
				check(failures, ship.getBlocks().stream().anyMatch(ShipBlock::isHelm), "the boat has no helm aboard");
				check(failures, ship.getBlockCount() <= 40, "the free boat is " + ship.getBlockCount() + " blocks, not a little one");
				check(failures, ship.getLock() == null && ship.isForTheTaking(), "the boat is not there for the taking");
				shipId[0] = ship.getUUID();
			});

			// Taken: whoever takes her helm first sails her away and owns her.
			if (shipId[0] != null) {
				Vec3[] start = new Vec3[1];
				session.onServer(server -> {
					MultiBlockShipEntity ship = ship(server, shipId[0]);
					session.player().teleportTo(ship.getX() + 0.5, ship.getY() + 1, ship.getZ() + 0.5);
				});
				session.waitTicks(5);
				AtomicBoolean mounted = new AtomicBoolean();
				session.onServer(server -> {
					MultiBlockShipEntity ship = ship(server, shipId[0]);
					mounted.set(ship.tryMount(session.player()));
					start[0] = ship.position();
				});
				check(failures, mounted.get(), "a player could not take the boat's helm");
				if (mounted.get()) {
					session.onServer(server -> {
						MultiBlockShipEntity ship = ship(server, shipId[0]);
						check(failures, !ship.isDocked(), "the boat did not leave her mooring with her pilot");
						check(failures, ship.getLock() != null && ship.getLock().owner().equals(session.player().getUUID())
							&& !ship.isForTheTaking(), "the boat is not hers who took her helm");
					});
					for (int tick = 0; tick < 40; tick++) {
						session.onServer(server -> thrust(ship(server, shipId[0])));
						session.waitTicks(1);
					}
					session.onServer(server -> {
						double run = ship(server, shipId[0]).position().distanceTo(start[0]);
						check(failures, run > 3, "the boat did not sail: she went only " + run + " blocks");
						session.player().stopRiding();
					});
					session.waitTicks(5);
					session.onServer(server -> check(failures, ship(server, shipId[0]).isDocked(),
						"the boat did not moor again when her pilot let go"));
				}
			}

			// One a village: the slip counts against its group, and a village that has one is not offered another.
			session.onServer(server -> {
				StructureEntry entry = entry();
				VillageData village = new VillageData(center);
				check(failures, village.canBuild(entry), "a village with no slip may not build one");
				village.recordLimitGroup(entry.limitGroup());
				check(failures, !village.canBuild(entry), "a village that has a slip may build another");
			});

			if (!failures.isEmpty()) throw new AssertionError("the boatwright's slip:\n  " + String.join("\n  ", failures));
		});
	}

	private static StructureEntry entry() {
		StructureEntry entry = justfatlard.village_builder.Main.STRUCTURE_REGISTRY.get(BoatwrightsSlip.ID);
		if (entry == null) throw new AssertionError("the boatwright's slip is not in Village Builder's list");
		return entry;
	}

	private static List<MultiBlockShipEntity> ships(MinecraftServer server, BlockPos near) {
		return server.overworld().getEntitiesOfClass(MultiBlockShipEntity.class, new AABB(near).inflate(24));
	}

	private static MultiBlockShipEntity ship(MinecraftServer server, UUID id) {
		if (server.overworld().getEntity(id) instanceof MultiBlockShipEntity ship) return ship;
		throw new AssertionError("the boat is gone");
	}

	/** One tick of full ahead, the way her pilot's W gives it. */
	private static void thrust(MultiBlockShipEntity ship) {
		try {
			var physics = field(ship, "physics");
			var facing = (net.minecraft.core.Direction) field(ship, "helmFacing");
			float yaw = (float) field(ship, "yawRadians");
			physics.getClass().getMethod("applyAcceleration", float.class, net.minecraft.core.Direction.class, float.class)
				.invoke(physics, 1.0F, facing, yaw);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("could not drive the ship", e);
		}
	}

	private static Object field(Object owner, String name) throws ReflectiveOperationException {
		var field = owner.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field.get(owner);
	}

	/** Force-loads the chunks between two corners, and waits until every one of them is in. */
	private static void load(Smoke.Session session, BlockPos from, BlockPos to) {
		int x0 = Math.min(from.getX(), to.getX()), x1 = Math.max(from.getX(), to.getX());
		int z0 = Math.min(from.getZ(), to.getZ()), z1 = Math.max(from.getZ(), to.getZ());
		session.onServer(server -> {
			for (int cx = SectionPos.blockToSectionCoord(x0); cx <= SectionPos.blockToSectionCoord(x1); cx++) {
				for (int cz = SectionPos.blockToSectionCoord(z0); cz <= SectionPos.blockToSectionCoord(z1); cz++) {
					server.overworld().setChunkForced(cx, cz, true);
				}
			}
		});
		AtomicBoolean ready = new AtomicBoolean();
		for (int tries = 0; tries < 120 && !ready.get(); tries++) {
			session.waitTicks(10);
			session.onServer(server -> {
				boolean all = true;
				for (int cx = SectionPos.blockToSectionCoord(x0); cx <= SectionPos.blockToSectionCoord(x1) && all; cx++) {
					for (int cz = SectionPos.blockToSectionCoord(z0); cz <= SectionPos.blockToSectionCoord(z1) && all; cz++) {
						all = server.overworld().hasChunk(cx, cz);
					}
				}
				ready.set(all);
			});
		}
		if (!ready.get()) throw new AssertionError("the ground at " + from + " to " + to + " never loaded");
	}

	private static void check(List<String> failures, boolean condition, String failure) {
		if (!condition) failures.add(failure);
	}
}
