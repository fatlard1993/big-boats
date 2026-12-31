package justfatlard.big_boats.fleet;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import justfatlard.big_boats.ship.MultiBlockShipEntity;
import justfatlard.big_boats.ship.ShipBlock;
import justfatlard.big_boats.util.PlayerInputStorage;
import justfatlard.big_boats.util.RelativeBlockPos;
import justfatlard.pandorical.gametest.Pictures;
import justfatlard.pandorical.gametest.Smoke;
import justfatlard.pvp_dimensions.api.GameRun;
import justfatlard.pvp_dimensions.api.Setting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A fleet battle fought through: both ships built on the water and christened, a sailor set down
 * on their own deck and sent back to it after dying, their own ship kept from their own hands and
 * the other's helm from their steering, arrows weakening a helm in port, a ship sailed at the
 * arena's edge stopping inside it with her pilot aboard, a burning arrow setting a sail alight at
 * sea and the fire taking it, a blast taking a ship's blocks at sea, fire carried ashore when she
 * docks, the less battered ship crowned when time runs out, TNT beside a helm breaking it and losing
 * the battle, and both ships gone when it ends.
 *
 * <p>Played on a stand-in for PvP Dimensions' arena: the game is handed what an arena hands it,
 * with water in two basins where the arena would have open sea.
 */
public final class FleetBattlePlays implements FabricClientGameTest {
	private static final int WIDTH = 80;

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, "big-boats-justfatlard", session -> {
			// Creative, so the blast at sea beside the helm the sailor holds cannot kill them; set from the
			// server, since the test player may not run commands.
			ask(session, server -> {
				session.player().setGameMode(net.minecraft.world.level.GameType.CREATIVE);
				check(session.player().isCreative(), "the sailor is not in creative, and the blast at sea would kill them");
				return null;
			});
			FleetBattle game = new FleetBattle();
			Arena run = ask(session, server -> new Arena(server.overworld(), session.player().blockPosition().above(30)));

			ask(session, server -> {
				ServerPlayer player = session.player();
				game.begin(run);
				check(run.ended == null, "the battle ended as it began: " + run.ended);
				for (int team = 0; team < 2; team++) {
					MultiBlockShipEntity ship = FleetBattle.shipOf(run, team);
					check(ship != null && ship.isDocked(), "team " + team + "'s ship was not christened and moored");
					int[] count = FleetBattle.count(run, team);
					check(count[0] == FleetBattle.HELM_STRENGTH && count[1] == 78 && count[2] == 78,
						"team " + team + "'s sloop is not whole: helm, hull, start " + java.util.Arrays.toString(count));
					check(ship.getBlocks().stream().allMatch(block -> !block.blockState().isAir()), "a sloop carries air");
				}
				player.getInventory().clearContent();
				game.joined(run, player);
				// With nothing added by another mod, the ships are as they are drawn and the kit is the battle's own.
				MultiBlockShipEntity drawn = FleetBattle.shipOf(run, 0);
				var plan = Hulls.draw(Hulls.Kind.SMALL, net.minecraft.core.Direction.WEST, net.minecraft.world.item.DyeColor.RED);
				check(drawn.getBlocks().stream().allMatch(block -> {
					var planned = plan.get(new BlockPos(block.relativePos().x(), block.relativePos().y(), block.relativePos().z()));
					return planned != null && block.blockState().is(planned.getBlock());
				}), "the red sloop is not built as she is drawn");
				List<String> kit = new ArrayList<>();
				for (ItemStack stack : player.getInventory()) if (!stack.isEmpty()) kit.add(stack.getCount() + " " + stack.getItem());
				check(kit.equals(List.of("1 minecraft:water_bucket", "4 minecraft:tnt", "1 minecraft:flint_and_steel")), "the kit is " + kit);
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				check(player.blockPosition().getY() == ours.getHelmBlockPos().getY()
						&& player.blockPosition().distSqr(ours.getHelmBlockPos()) <= 9,
					"the sailor was not set down on their own deck: at " + player.blockPosition() + ", helm " + ours.getHelmBlockPos());
				check(player.getInventory().contains(new ItemStack(Items.TNT)), "the sailor was handed no TNT");

				MultiBlockShipEntity theirs = FleetBattle.shipOf(run, 1);
				BlockPos ourPlank = ours.getDockedBlockPositions().stream().filter(pos -> !pos.equals(ours.getHelmBlockPos())).findFirst().orElseThrow();
				BlockPos theirPlank = theirs.getDockedBlockPositions().stream().filter(pos -> !pos.equals(theirs.getHelmBlockPos())).findFirst().orElseThrow();
				check(game.protects(run, ourPlank, player), "a sailor may break their own ship");
				check(!game.protects(run, ourPlank, null), "a blast cannot touch a ship's planks");
				check(!game.protects(run, theirPlank, player), "a sailor may not break the other ship");
				check(game.protects(run, theirs.getHelmBlockPos(), player) && game.protects(run, ours.getHelmBlockPos(), null),
					"a helm can be broken as a block, not only by its strength running out");
				check(game.useBlock(run, player, theirs.getHelmBlockPos(), InteractionHand.MAIN_HAND) == InteractionResult.FAIL,
					"a sailor may take the other ship's helm");
				check(game.useBlock(run, player, ours.getHelmBlockPos(), InteractionHand.MAIN_HAND) == InteractionResult.PASS,
					"a sailor may not take their own ship's helm");
				String status = game.status(run, player);
				check(status != null && status.startsWith("Your helm 20/20, hull 100%"), "the scoreboard says " + status);

				// Arrows from nobody's bow count against both ships: one plain, one burning, at their helm.
				shoot(server.overworld(), Vec3.atCenterOf(theirs.getHelmBlockPos()).add(0, 3, 0), false);
				return null;
			});
			session.waitTicks(10);
			ask(session, server -> {
				MultiBlockShipEntity theirs = FleetBattle.shipOf(run, 1);
				check(FleetBattle.count(run, 1)[0] == FleetBattle.HELM_STRENGTH - 1, "a plain arrow did not weaken a moored helm: " + FleetBattle.count(run, 1)[0]);
				shoot(server.overworld(), Vec3.atCenterOf(theirs.getHelmBlockPos()).add(0, 3, 0), true);
				return null;
			});
			session.waitTicks(10);
			ask(session, server -> {
				check(FleetBattle.count(run, 1)[0] == FleetBattle.HELM_STRENGTH - 3, "a burning arrow did not weaken a helm twice as much: " + FleetBattle.count(run, 1)[0]);
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				check(ours.tryMount(session.player()), "the sailor could not take their own helm");
				return null;
			});
			session.waitTicks(10);

			// Astern to the arena's east edge, over water carved out to past it: she stops inside, pilot aboard.
			ask(session, server -> {
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				check(!ours.isDocked(), "she did not set sail with her pilot");
				BlockPos helm = ours.getHelmBlockPos();
				int beyond = run.at(WIDTH + 8, 0, 0).getX();
				run.fill(new BlockPos(helm.getX(), helm.getY() - 8, helm.getZ() - 7), new BlockPos(beyond + 1, helm.getY() - 1, helm.getZ() + 7), Blocks.STONE);
				run.fill(new BlockPos(helm.getX(), helm.getY() - 7, helm.getZ() - 6), new BlockPos(beyond, helm.getY() - 1, helm.getZ() + 6), Blocks.WATER);
				run.fill(new BlockPos(helm.getX(), helm.getY(), helm.getZ() - 7), new BlockPos(beyond + 1, helm.getY() + 8, helm.getZ() + 7), Blocks.AIR);
				return null;
			});
			Input astern = new Input(false, true, false, false, false, false, false);
			for (int tick = 0; tick < 400; tick++) {
				ask(session, server -> {
					PlayerInputStorage.setInput(session.player().getUUID(), astern);
					return null;
				});
				session.waitTicks(1);
			}
			ask(session, server -> {
				PlayerInputStorage.setInput(session.player().getUUID(), Input.EMPTY);
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				double past = FleetBattle.waters(run, ours).applyAsDouble(ours.pose());
				check(past > -1.0, "she never reached the arena's edge to be stopped by it: " + past + " short of it, helm at " + ours.getHelmBlockPos());
				check(past <= 0, "she sailed " + past + " past the arena's edge");
				check(session.player().getVehicle() == ours, "her pilot was put off her at the arena's edge");
				return null;
			});

			// For the picture, the stand-in's basins in the sky become open sea round her, as a real
			// arena's would be; after the edge has stopped her, so that is tested on the stand-in as ever.
			if (Pictures.wanted()) ask(session, server -> {
				int surface = FleetBattle.shipOf(run, 0).getHelmBlockPos().getY() - 1;
				BlockPos from = run.at(-40, 0, -40), to = run.at(WIDTH + 40, 0, WIDTH + 40);
				for (BlockPos pos : BlockPos.betweenClosed(from.atY(surface - 3), to.atY(surface))) {
					var state = server.overworld().getBlockState(pos);
					if (!state.isAir() && !state.is(Blocks.STONE)) continue;
					server.overworld().setBlock(pos, (pos.getY() == surface - 3 ? Blocks.STONE : Blocks.WATER).defaultBlockState(), Block.UPDATE_CLIENTS);
				}
				return null;
			});

			// At sea: a burning arrow into her highest sail.
			RelativeBlockPos[] sail = new RelativeBlockPos[1];
			ask(session, server -> {
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				ShipBlock top = ours.getBlocks().stream().filter(block -> block.blockState().is(Blocks.WOOL.red()))
					.max(java.util.Comparator.comparingInt(block -> block.relativePos().y())).orElseThrow();
				sail[0] = top.relativePos();
				Vec3 over = ours.pose().toWorldPoint(new Vec3(sail[0].x() + 0.5, sail[0].y() + 3.5, sail[0].z() + 0.5));
				shoot(server.overworld(), over, true);
				return null;
			});
			session.waitTicks(10);
			ask(session, server -> {
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				check(FleetBattle.alight(run, 0) >= 1, "a burning arrow at sea did not set the sail it struck alight");
				check(ours.getBlocks().stream().anyMatch(block -> block.relativePos().equals(sail[0])), "a sail struck at sea was gone before it had burnt");
				check(FleetBattle.count(run, 0)[1] == 78, "her hull is counted " + FleetBattle.count(run, 0)[1] + " with a sail only alight");
				// On her deck two ahead of the helm: the red sloop's bow points west, her own -x.
				Vec3 near = ours.pose().toWorldPoint(new Vec3(-1.5, 0.5, 0.5));
				PrimedTnt tnt = new PrimedTnt(server.overworld(), near.x, near.y, near.z, null);
				tnt.setFuse(3);
				server.overworld().addFreshEntity(tnt);
				return null;
			});
			session.waitTicks(10);
			ask(session, server -> {
				int[] count = FleetBattle.count(run, 0);
				check(count[1] <= 78 - 5, "TNT beside her at sea took only " + (78 - count[1]) + " blocks");
				check(count[0] == FleetBattle.HELM_STRENGTH - FleetBattle.blastHit(2.0), "TNT two from her helm left it at " + count[0]);
				return null;
			});
			// Long enough for any sail block to burn through, counted in the server's ticks so the
			// picture taken meanwhile does not give the fire longer.
			int lit = ask(session, MinecraftServer::getTickCount);
			if (Pictures.wanted()) {
				session.waitTicks(40);
				picture(session, "fleet_battle");
			}
			session.waitTicks(Math.max(0, 240 - (ask(session, MinecraftServer::getTickCount) - lit)));
			int[] alightAtSea = new int[1];
			ask(session, server -> {
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				check(ours.getBlocks().stream().noneMatch(block -> block.relativePos().equals(sail[0])), "the sail alight at sea never burnt away");
				alightAtSea[0] = FleetBattle.alight(run, 0);
				session.player().stopRiding();
				return null;
			});
			session.waitTicks(10);
			ask(session, server -> {
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				check(ours.isDocked(), "she did not dock when her pilot stepped off");
				if (alightAtSea[0] > 0) {
					boolean ashore = ours.getDockedBlockPositions().stream().anyMatch(pos -> java.util.Arrays.stream(net.minecraft.core.Direction.values())
						.anyMatch(side -> server.overworld().getBlockState(pos.relative(side)).is(Blocks.FIRE)));
					check(ashore, alightAtSea[0] + " of her blocks were alight at sea and none burns in port");
					check(FleetBattle.alight(run, 0) == 0, "fire at sea outlived her docking");
					// Put out, so what is left of her is not burnt below a third before the battle is won.
					for (BlockPos pos : ours.getDockedBlockPositions()) {
						for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
							if (server.overworld().getBlockState(pos.relative(side)).is(Blocks.FIRE)) server.overworld().setBlock(pos.relative(side), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
						}
					}
				}
				int carried = ours.getBlockCount();
				game.tick(run);
				check(FleetBattle.count(run, 0)[1] == carried, "in port her hull is counted " + FleetBattle.count(run, 0)[1] + ", carrying " + carried);
				check(run.won < 0, "a battered ship lost before her helm broke");
				// Time up now would crown the less battered: theirs.
				check(game.timeUp(run) && run.won == 1, "time up crowned team " + run.won + ", not the less battered ship");
				run.won = -1;

				ServerPlayer player = session.player();
				player.teleportTo(server.overworld(), player.getX() + 12, player.getY() + 4, player.getZ(), Set.of(), 0F, 0F, true);
				game.respawned(run, player);
				return null;
			});
			session.waitTicks(20);
			ask(session, server -> {
				MultiBlockShipEntity ours = FleetBattle.shipOf(run, 0);
				ServerPlayer player = session.player();
				check(player.blockPosition().distSqr(ours.getHelmBlockPos()) <= 9, "after dying the sailor was not put back aboard: at "
					+ player.blockPosition() + ", helm " + ours.getHelmBlockPos());
				return null;
			});

			// TNT lit right beside their moored helm breaks it. It goes off harmlessly to the world: an
			// arena keeps a blast off a helm block, and this stand-in for one does not.
			ask(session, server -> {
				server.overworld().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.TNT_EXPLODES, false, server);
				Vec3 beside = Vec3.atBottomCenterOf(FleetBattle.shipOf(run, 1).getHelmBlockPos()).add(1, 0, 0);
				PrimedTnt tnt = new PrimedTnt(server.overworld(), beside.x, beside.y, beside.z, null);
				tnt.setFuse(3);
				server.overworld().addFreshEntity(tnt);
				return null;
			});
			session.waitTicks(10);
			ask(session, server -> {
				server.overworld().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.TNT_EXPLODES, true, server);
				check(FleetBattle.count(run, 1)[0] == 0, "TNT beside their helm left it " + FleetBattle.count(run, 1)[0] + " strength");
				game.tick(run);
				check(run.won == 0 && run.how != null && run.how.contains("helm"), "breaking their helm won " + run.won + ": " + run.how + (run.ended != null ? ", ended: " + run.ended : "") + "; red helm, hull, start " + java.util.Arrays.toString(FleetBattle.count(run, 0)));
				List<BlockPos> helms = new ArrayList<>();
				List<MultiBlockShipEntity> ships = new ArrayList<>();
				for (int team = 0; team < 2; team++) {
					ships.add(FleetBattle.shipOf(run, team));
					helms.add(FleetBattle.shipOf(run, team).getHelmBlockPos());
				}
				game.end(run);
				for (int team = 0; team < 2; team++) {
					check(ships.get(team).isRemoved(), "team " + team + "'s ship outlived the battle");
					check(!server.overworld().getBlockState(helms.get(team)).is(justfatlard.big_boats.BigBoats.HELM_BLOCK), "team " + team + "'s helm was left standing");
				}
				return null;
			});
		});
		System.out.println("[big-boats test] PASSED FleetBattlePlays");
	}

	/**
	 * The docs' picture: the pilot's own view of her, from behind the helm, with the HUD up for the
	 * kit in hand. Taken here rather than through {@link Pictures#shoot}, which wants the
	 * connection a session keeps to itself, and copied into screenshots/ as it would copy it.
	 */
	private static void picture(Smoke.Session session, String name) {
		ClientGameTestContext context = session.context();
		boolean hidden = context.computeOnClient(client -> client.gui.hud.isHidden());
		if (hidden) context.runOnClient(client -> client.gui.hud.toggle());
		context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
		context.waitTick();
		// Round to her quarter, looking down on her deck and on along the arena; the badge and the
		// edge's warning out of the way.
		session.onServer(server -> justfatlard.pandorical.api.PandoricalApi.hud().hide(session.player(), "pandorical:notices_badge"));
		context.runOnClient(client -> {
			client.player.setYRot(120F);
			client.player.setXRot(25F);
			client.gui.hud.setOverlayMessage(net.minecraft.network.chat.Component.empty(), false);
		});
		context.waitTicks(2);
		Path shot = context.takeScreenshot(TestScreenshotOptions.of(name).withSize(Pictures.WIDTH, Pictures.HEIGHT).disableCounterPrefix());
		if (hidden) context.runOnClient(client -> client.gui.hud.toggle());
		// The test runs in build/run/clientGameTest.
		Path folder = Path.of("").toAbsolutePath().getParent().getParent().getParent().resolve("screenshots");
		try {
			Files.createDirectories(folder);
			Files.copy(shot, folder.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			throw new AssertionError("could not keep the picture " + name + " in " + folder, e);
		}
	}

	private static void shoot(ServerLevel level, Vec3 from, boolean burning) {
		Arrow arrow = new Arrow(level, from.x, from.y, from.z, new ItemStack(Items.ARROW), null);
		arrow.setDeltaMovement(0, -1.5, 0);
		if (burning) arrow.setRemainingFireTicks(400);
		level.addFreshEntity(arrow);
	}

	private static <T> T ask(Smoke.Session session, Function<MinecraftServer, T> question) {
		AtomicReference<T> answer = new AtomicReference<>();
		session.onServer(server -> answer.set(question.apply(server)));
		return answer.get();
	}

	private static void check(boolean holds, String otherwise) {
		if (!holds) throw new AssertionError(otherwise);
	}

	/**
	 * What an arena hands a game, for one test player on the first team: a square of ground
	 * {@link #WIDTH} wide in the sky, each place asked for a basin of water, and a record of how it
	 * ended.
	 */
	static final class Arena implements GameRun {
		/** Which side every player is on, and the switches turned the other way from their default. */
		int side;
		final java.util.Set<String> flipped = new java.util.HashSet<>();
		private final ServerLevel level;
		private final BlockPos center;
		private final CompoundTag data = new CompoundTag();
		int won = -1;
		@Nullable String how;
		@Nullable String ended;

		Arena(ServerLevel level, BlockPos center) {
			this.level = level;
			this.center = center;
		}

		@Override public String id() { return "fleet-battle-test"; }
		@Override public ServerLevel level() { return level; }
		@Override public List<ServerPlayer> players() { return List.copyOf(level.players()); }
		@Override public boolean alone() { return false; }
		@Override public int firstLevel() { return 0; }
		@Override public BlockPos center() { return center; }
		@Override public BlockPos at(int east, int y, int south) { return center.offset(east - WIDTH / 2, y, south - WIDTH / 2); }
		@Override public int width() { return WIDTH; }
		@Override public int team(ServerPlayer player) { return side; }
		@Override public int teams() { return 2; }
		@Override public String teamName(int team) { return team == 0 ? "Red" : "Blue"; }
		@Override public int secondsLeft() { return -1; }
		@Override public void title(ServerPlayer player, String title, @Nullable String subtitle) {}
		@Override public void keep(net.minecraft.world.entity.Entity mob) {}
		@Override public void watch(net.minecraft.server.level.ServerPlayer player) {}
		@Override public @Nullable BlockPos placed(String name) { return null; }
		@Override public void release(String name) {}

		/** The two ends of the water, across the middle from each other. */
		@Override
		public BlockPos start(int team) {
			int out = (int) (WIDTH * 0.32 / Math.sqrt(2));
			return team == 0 ? at(WIDTH / 2 + out, 0, WIDTH / 2 + out) : at(WIDTH / 2 - out, 0, WIDTH / 2 - out);
		}
		@Override public CompoundTag data() { return data; }
		@Override public void tell(String words) { System.out.println("[big-boats test] told: " + words); }

		@Override
		public @Nullable BlockPos place(String name, int east, int south, int reach, int headroom, boolean guarded) {
			BlockPos middle = at(east, 0, south);
			fill(middle.offset(-reach - 1, -8, -reach - 1), middle.offset(reach + 1, -1, reach + 1), Blocks.STONE);
			fill(middle.offset(-reach, -7, -reach), middle.offset(reach, -1, reach), Blocks.WATER);
			fill(middle.offset(-reach - 1, 0, -reach - 1), middle.offset(reach + 1, headroom, reach + 1), Blocks.AIR);
			return middle;
		}

		void fill(BlockPos from, BlockPos to, Block block) {
			for (BlockPos pos : BlockPos.betweenClosed(from, to)) level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
		}

		@Override public boolean toggle(Setting.Toggle setting) { return setting.byDefault() != flipped.contains(setting.key()); }
		@Override public int number(Setting.Number setting) { return setting.byDefault(); }
		@Override public String choice(Setting.Choice setting) { return setting.byDefault(); }
		@Override public void winPlayer(ServerPlayer player, String how) { this.won = 0; this.how = how; }
		@Override public void winTeam(int team, String how) { this.won = team; this.how = how; }
		@Override public void winTogether(String how) { this.ended = "together: " + how; }
		@Override public void end(String why) { this.ended = why; }
		@Override public int solved(ServerPlayer player) { return 0; }
		@Override public void solve(ServerPlayer player, int level) {}

		@Override
		public Guide guide(String name, @Nullable String disguise, BlockPos at, float yaw, Consumer<ServerPlayer> clicked) {
			throw new UnsupportedOperationException("a fleet battle stands no guide");
		}
	}
}
